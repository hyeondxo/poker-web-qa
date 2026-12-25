package poker.server

import scala.concurrent.duration.*
import scala.util.{Failure, Success}

import org.apache.pekko.actor.typed.{ActorRef, Behavior, SupervisorStrategy}
import org.apache.pekko.actor.typed.scaladsl.{ActorContext, Behaviors, TimerScheduler}
import org.apache.pekko.persistence.typed.{PersistenceId, RecoveryCompleted}
import org.apache.pekko.persistence.typed.scaladsl.{Effect, EventSourcedBehavior}

import poker.engine.{Action, Betting}

/** 방에 시키는 일. 사람이 보낸 명령은 자리 토큰의 해시로 누구인지 정한다. */
enum LobbyCommand:
  case AddBot
  case RemoveBot(seat: Int)
  case Leave
  case Start

/** 새 자리와 그 자리의 토큰. 토큰은 이때 한 번만 밖에 나간다. */
final case class Ticket(code: String, seat: Int, token: String)

/** 서버가 정하는 값들
  *
  * @param handPauseMillis
  *   핸드가 끝난 뒤 결과를 볼 시간. 0이 아니면 [[Replay.pauseMillis]]가 공개 시간을 더한다.
  * @param botDelayMillis
  *   봇이 행동하기 전에 기다리는 시간의 범위
  * @param now
  *   지금 시각(밀리초). 서버가 시간을 재는 것은 모두 이것으로 한다. 저장해 두고 비교하므로 1970년부터의 시각이다.
  * @param tickMillis
  *   시간이 다 됐는지 살피는 간격. 0이면 스스로 살피지 않고 `Msg.Tick`을 받을 때만 살핀다(시계를 직접 움직일 때).
  */
final case class Env(
    dice: Dice,
    handLog: HandLog,
    handPauseMillis: Long = 4000,
    botDelayMillis: (Long, Long) = (1000, 2000),
    now: () => Long = Env.systemClock,
    tickMillis: Long = 200
)

object Env:
  /** 켠 때의 시각에서 뒤로 가지 않는 시계로 잰다. */
  val systemClock: () => Long =
    val started = System.currentTimeMillis() - System.nanoTime() / 1_000_000
    () => started + System.nanoTime() / 1_000_000

object TournamentActor:
  enum Msg:
    case Create(
        levelMinutes: Int,
        nickname: String,
        quick: Boolean,
        replyTo: ActorRef[Either[RoomError, Ticket]]
    )
    case Join(nickname: String, replyTo: ActorRef[Either[RoomError, Ticket]])
    case Lobby(token: String, command: LobbyCommand, replyTo: ActorRef[Either[RoomError, Unit]])
    case Act(
        token: String,
        hand: Int,
        turn: Int,
        action: Action,
        replyTo: ActorRef[Either[RoomError, Unit]]
    )
    case Get(replyTo: ActorRef[Either[RoomError, Room]])

    /** 자리 비움에서 "돌아오기"를 누름 */
    case Return(token: String, replyTo: ActorRef[Either[RoomError, Unit]])

    /** 시간이 다 됐는지 살핀다 */
    case Tick

    /** 화면 하나를 붙인다. 붙으면 지금 상태를 곧바로 보낸다. */
    case Subscribe(
        token: String,
        screen: ActorRef[String],
        replyTo: ActorRef[Either[RoomError, Int]]
    )
    case Unsubscribe(screen: ActorRef[String])
    case BotTurn
    case NextHand
    case Logged(failure: Option[Throwable])

  private type Result = Effect[RoomEvent, Room]

  /** 토너먼트 하나를 액터 하나가 맡는다. 이벤트를 저장한 뒤에만 상태가 바뀐다. 저장이 실패해 결과를 알 수 없으면 답하지 않고 멈췄다가 저장된 기록으로 되살린다. */
  def apply(code: String, env: Env): Behavior[Msg] =
    Behaviors.setup: context =>
      Behaviors.withTimers: timers =>
        Handler(code, env, context, timers).behavior

  private final class Handler(
      code: String,
      env: Env,
      context: ActorContext[Msg],
      timers: TimerScheduler[Msg]
  ):
    /** 시간을 마지막으로 넣은 때. 되살린 뒤에는 되살린 때부터 잰다. */
    private var since = env.now()

    /** 붙어 있는 화면과 그 자리의 토큰 해시. 액터가 되살아나도 남아서, 되살린 상태를 다시 보낸다. */
    private var screens = Map.empty[ActorRef[String], String]

    def behavior: Behavior[Msg] =
      if env.tickMillis > 0 then timers.startTimerWithFixedDelay(Msg.Tick, env.tickMillis.millis)
      EventSourcedBehavior[Msg, RoomEvent, Room](
        PersistenceId("tournament", code),
        Room.empty,
        handle,
        _.apply(_)
      )
        .snapshotWhen((_, event, _) => event == RoomEvent.Game(poker.engine.Event.HandEnded))
        .onPersistFailure(
          SupervisorStrategy.restartWithBackoff(200.millis, 2.seconds, 0.1)
        )
        .receiveSignal { case (room, RecoveryCompleted) =>
          since = env.now()
          // 마지막 핸드를 표에 쓰기 전에 꺼졌을 수 있어 다시 쓴다.
          writeHand(room)
          scheduleNext(room)
          scheduleBot(room)
          broadcast(room)
        }

    private def handle(room: Room, message: Msg): Result =
      message match
        case Msg.Create(levelMinutes, nickname, quick, replyTo) =>
          val token = env.dice.token()
          val made =
            for
              created <- Room.create(room, levelMinutes)
              withRoom = created.foldLeft(room)(_.apply(_))
              joined <- Room.join(withRoom, nickname, hashToken(token))
              withHost = joined.foldLeft(withRoom)(_.apply(_))
              filled <- if quick then quickStart(withHost) else Right(Vector.empty)
            yield created ++ joined ++ filled
          made match
            case Left(error)   => Effect.reply(replyTo)(Left(error))
            case Right(events) =>
              save(events).thenReply(replyTo)(next =>
                Right(Ticket(code, next.seatOf(hashToken(token)).get, token))
              )

        case Msg.Join(nickname, replyTo) =>
          val token = env.dice.token()
          Room.join(room, nickname, hashToken(token)) match
            case Left(error)   => Effect.reply(replyTo)(Left(error))
            case Right(events) =>
              save(events).thenReply(replyTo)(next =>
                Right(Ticket(code, next.seatOf(hashToken(token)).get, token))
              )

        case Msg.Lobby(token, command, replyTo) =>
          seatOf(room, token).flatMap(lobby(room, _, command)) match
            case Left(error)   => Effect.reply(replyTo)(Left(error))
            case Right(events) => save(events).thenReply(replyTo)(_ => Right(()))

        case Msg.Act(token, hand, turn, action, replyTo) =>
          val time = elapsed(room)
          val timed = time.foldLeft(room)(_.apply(_))
          seatOf(room, token) match
            case Left(error) => Effect.reply(replyTo)(Left(error))
            // 받은 때에 시간이 다 됐으면 늦은 행동이다(ON09).
            case Right(seat) if due(timed, 0).contains(seat) =>
              save(time ++ Room.forced(timed, seat))
                .thenReply(replyTo)(_ => Left(RoomError.TooLate))
            case Right(seat) =>
              Room.act(timed, seat, hand, turn, action) match
                case Left(error)   => Effect.reply(replyTo)(Left(error))
                case Right(events) => save(time ++ events).thenReply(replyTo)(_ => Right(()))

        case Msg.Return(token, replyTo) =>
          seatOf(room, token) match
            case Left(error) => Effect.reply(replyTo)(Left(error))
            case Right(seat) =>
              save(Room.comeBack(room, seat)).thenReply(replyTo)(_ => Right(()))

        case Msg.Tick =>
          due(room, env.now() - since).fold(Effect.none[RoomEvent, Room]) { seat =>
            val time = elapsed(room)
            save(time ++ Room.forced(time.foldLeft(room)(_.apply(_)), seat))
          }

        case Msg.Subscribe(token, screen, replyTo) =>
          seatOf(room, token) match
            case Left(error) => Effect.reply(replyTo)(Left(error))
            case Right(seat) =>
              screens = screens.updated(screen, hashToken(token))
              context.watchWith(screen, Msg.Unsubscribe(screen))
              val back = Room.comeBack(room, seat)
              if back.isEmpty then
                screen ! viewOf(room, seat)
                Effect.reply(replyTo)(Right(seat))
              else save(back).thenReply(replyTo)(_ => Right(seat))

        case Msg.Unsubscribe(screen) =>
          screens = screens.removed(screen)
          Effect.none

        case Msg.Get(replyTo) =>
          Effect.reply(replyTo)(Either.cond(room.created, room, RoomError.RoomNotFound))

        case Msg.BotTurn =>
          botToAct(room).fold(Effect.none[RoomEvent, Room]) { seat =>
            save(elapsed(room) ++ botAction(room, seat))
          }

        case Msg.NextHand =>
          if !room.betweenHands then Effect.none
          else
            val time = elapsed(room)
            val timed = time.foldLeft(room)(_.apply(_))
            save(time ++ Room.nextHand(timed, env.dice.deck()))

        case Msg.Logged(failure) =>
          failure.foreach(context.log.error("핸드 기록을 쓰지 못했습니다", _))
          Effect.none

    private def save(events: Vector[RoomEvent]) =
      Effect
        .persist[RoomEvent, Room](events)
        .thenRun { (next: Room) =>
          if events.exists(isTiming) then since = env.now()
          if events.contains(RoomEvent.Game(poker.engine.Event.HandEnded)) then writeHand(next)
          scheduleNext(next)
          scheduleBot(next)
          broadcast(next)
        }

    private def viewOf(room: Room, seat: Int): String =
      ujson.write(SeatView.of(code, room, seat, (env.now() - since).max(0)))

    /** 화면마다 그 자리에서 보이는 전체 상태를 보낸다. 자리가 없어진 화면에는 알린다. */
    private def broadcast(room: Room): Unit =
      screens.foreach { (screen, tokenHash) =>
        room.seatOf(tokenHash) match
          case Some(seat) => screen ! viewOf(room, seat)
          case None       =>
            screen ! ujson.write(ujson.Obj("type" -> "error", "reason" -> "INVALID_TOKEN"))
      }

    private def isTiming(event: RoomEvent): Boolean =
      event match
        case RoomEvent.Started(_)                               => true
        case RoomEvent.Game(_: poker.engine.Event.TimeAdvanced) => true
        case RoomEvent.TurnSpent(_)                             => true
        case _                                                  => false

    /** 서버가 대신 행동해야 하는 자리. 자리 비움이면 바로, 아니면 30초와 추가 시간을 다 썼을 때다(ON02, ON03).
      *
      * @param passed
      *   `room`에 아직 넣지 않은 시간
      */
    private def due(room: Room, passed: Long): Option[Int] =
      room.humanToAct.filter(seat =>
        room.away(seat) || passed >= room.turnRemainingMillis + room.extraMillis(seat)
      )

    private def elapsed(room: Room): Vector[RoomEvent] =
      Room.advance(room, (env.now() - since).max(0))

    private def scheduleNext(room: Room): Unit =
      if room.betweenHands && !timers.isTimerActive(Msg.NextHand) then
        val pause = if room.humanDealt then Replay.pauseMillis(room, env.handPauseMillis) else 0
        timers.startSingleTimer(Msg.NextHand, Msg.NextHand, pause.millis)

    private def scheduleBot(room: Room): Unit =
      if botToAct(room).isDefined && !timers.isTimerActive(Msg.BotTurn) then
        val (min, max) = env.botDelayMillis
        val delay = if humansOut(room) || max <= 0 then 0L else env.dice.between(min, max)
        timers.startSingleTimer(Msg.BotTurn, Msg.BotTurn, delay.millis)

    private def botToAct(room: Room): Option[Int] =
      Betting.toAct(room.game).filter(room.seats.get(_).exists(_.bot))

    /** 사람이 모두 탈락하면 볼 사람을 기다리지 않는다. */
    private def humansOut(room: Room): Boolean =
      room.seats.forall((seat, player) => player.bot || room.game.ranks.contains(seat))

    /** 봇은 자기 자리에서 보이는 것만 받는다. */
    private def botAction(room: Room, seat: Int): Vector[RoomEvent] =
      val random = Bot.random(room.botSeed.get, room.handNumber, room.turnNumber, seat)
      val chosen = Bot.decide(SeatView.of(code, room, seat, 0), random)
      def play(action: Action) =
        Room.act(room, seat, room.handNumber, room.turnNumber, action)
      play(chosen)
        .orElse {
          context.log.error("봇의 행동이 거절되어 체크나 폴드를 합니다: {}", chosen)
          play(Action.Check).orElse(play(Action.Fold))
        }
        .getOrElse(Vector.empty)

    private def writeHand(room: Room): Unit =
      HandRecord.of(room).foreach { record =>
        context.pipeToSelf(env.handLog.write(code, record)) {
          case Success(_)     => Msg.Logged(None)
          case Failure(error) => Msg.Logged(Some(error))
        }
      }

    private def seatOf(room: Room, token: String): Either[RoomError, Int] =
      if !room.created then Left(RoomError.RoomNotFound)
      else room.seatOf(hashToken(token)).toRight(RoomError.InvalidToken)

    private def lobby(room: Room, seat: Int, command: LobbyCommand): Room.Decision =
      command match
        case LobbyCommand.AddBot           => Room.addBot(room, seat)
        case LobbyCommand.RemoveBot(other) => Room.removeBot(room, seat, other)
        case LobbyCommand.Leave            => Room.leave(room, seat)
        case LobbyCommand.Start            => start(room, seat)

    private def start(room: Room, seat: Int): Room.Decision =
      val button = if room.seats.isEmpty then 1 else env.dice.pick(room.seats.keys.toVector)
      Room.start(room, seat, env.dice.seed(), button, env.dice.deck())

    /** "혼자 바로 시작": 사람 1명과 봇 3명 */
    private def quickStart(room: Room): Either[RoomError, Vector[RoomEvent]] =
      val host = room.host.get
      val filled = (1 to 3).foldLeft[Either[RoomError, (Room, Vector[RoomEvent])]](
        Right(room -> Vector.empty)
      ) { (current, _) =>
        current.flatMap { (r, done) =>
          Room.addBot(r, host).map(es => es.foldLeft(r)(_.apply(_)) -> (done ++ es))
        }
      }
      filled.flatMap((r, done) => start(r, host).map(done ++ _))
