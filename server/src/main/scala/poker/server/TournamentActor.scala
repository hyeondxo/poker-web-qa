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
    tickMillis: Long = 200,
    stage: Option[Stage] = None
):
  /** 시나리오를 재생하는 중이거나 화면이 열리기를 기다리는 방. 시간과 봇, 다음 핸드가 스스로 움직이지 않는다. */
  def held: Boolean = stage.exists(_.held)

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
        replyTo: ActorRef[Either[RoomError, Unit]],
        screen: Option[ActorRef[String]] = None,
        claimed: Option[Int] = None
    )

    /** 시작 뒤의 "나가기" */
    case Leave(
        token: String,
        screen: Option[ActorRef[String]],
        replyTo: ActorRef[Either[RoomError, Unit]]
    )

    /** 화면에서 신호가 옴 */
    case Signal(screen: ActorRef[String])

    /** 할 일이 없는 방의 액터를 끔 */
    case Stop
    case Get(replyTo: ActorRef[Either[RoomError, Room]])

    /** 자리 비움에서 "돌아오기"를 누름 */
    case Return(token: String, replyTo: ActorRef[Either[RoomError, Unit]])

    /** 시간이 다 됐는지 살핀다 */
    case Tick

    /** 화면 하나를 붙인다. 붙으면 지금 상태를 곧바로 보낸다. 같은 자리의 앞 화면은 밀려난다(ON08).
      *
      * @param order
      *   다시 접속하는 탭이 앞서 받은 번호. 새로 연 탭이면 없다.
      */
    case Subscribe(
        token: String,
        screen: ActorRef[String],
        replyTo: ActorRef[Either[RoomError, Int]],
        order: Option[Long] = None
    )
    case Unsubscribe(screen: ActorRef[String])
    case BotTurn
    case NextHand
    case Logged(failure: Option[Throwable])

    /** 시나리오 재생이 정하는 일(첫 시작, 다음 핸드, 봇의 행동). `decide`는 흐른 시간을 넣은 방을 받는다. */
    case Script(
        decide: Room => Either[String, Vector[RoomEvent]],
        replyTo: ActorRef[Either[String, Unit]]
    )

    /** 시나리오 재생이 상태를 읽음 */
    case Inspect(replyTo: ActorRef[Inspection])

  /** @param stored
    *   저장한 상태
    * @param now
    *   흐른 시간을 넣어 본 상태
    */
  final case class Inspection(stored: Room, now: Room, connected: Set[Int])

  private type Result = Effect[RoomEvent, Room]

  private val PingMessage = ujson.write(ujson.Obj("type" -> "ping"))
  private val ReplacedMessage = ujson.write(ujson.Obj("type" -> "replaced"))

  /** 토너먼트 하나를 액터 하나가 맡는다. 이벤트를 저장한 뒤에만 상태가 바뀐다. 저장이 실패해 결과를 알 수 없으면 답하지 않고 멈췄다가 저장된 기록으로 되살린다. */
  private val PingMillis = 5_000L

  /** 화면이 없고 요청도 없으면 액터를 끄기까지의 시간 */
  private val IdleMillis = 10_000L

  def apply(
      code: String,
      env: Env,
      idle: ActorRef[Msg] => Unit = _ => ()
  ): Behavior[Msg] =
    Behaviors.setup: context =>
      Behaviors.withTimers: timers =>
        Handler(code, env, context, timers, idle).behavior

  private final class Handler(
      code: String,
      env: Env,
      context: ActorContext[Msg],
      timers: TimerScheduler[Msg],
      idle: ActorRef[Msg] => Unit
  ):
    /** 시간을 마지막으로 넣은 때. 되살린 뒤에는 되살린 때부터 잰다. */
    private var since = env.now()

    /** 붙어 있는 화면. 자리마다 하나다. 액터가 되살아나도 남아서, 되살린 상태를 다시 보낸다. */
    private var screens = Map.empty[ActorRef[String], Screen]

    /** 자리마다 마지막 신호를 받은 때. 저장하지 않으므로 서버를 다시 켜면 모두 끊긴 것이다. */
    private var lastSeen = Map.empty[Int, Long]

    /** 가장 최근에 새로 연 탭의 번호. 켠 때의 시각보다 크게 매겨 서버를 다시 켜도 뒤에 연 탭의 번호가 크다. */
    private var lastOrder = 0L
    private var pingedAt = env.now()

    /** 화면에 마지막으로 알린 접속 자리 */
    private var toldConnected = Set.empty[Int]

    /** 마지막으로 요청을 받은 때 */
    private var usedAt = env.now()

    /** 되살린 직후라 접속한 사람이 없는지 아직 살피지 않음 */
    private var restored = false

    private final case class Screen(tokenHash: String, order: Long)

    def behavior: Behavior[Msg] =
      if !env.held then startTicking()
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
          restored = true
          // 끝난 핸드를 표에 쓰기 전에 꺼졌을 수 있다. 없는 것은 저널에서 채운다(액터를 막지 않고 뒤에서 한다).
          env.handLog.catchUp(code, room.finishedHands)
          scheduleNext(room)
          scheduleBot(room)
          broadcast(room)
        }

    private def startTicking(): Unit =
      if env.tickMillis > 0 then timers.startTimerWithFixedDelay(Msg.Tick, env.tickMillis.millis)

    private def handle(room: Room, message: Msg): Result =
      message match
        case Msg.Tick | Msg.Signal(_) | Msg.Unsubscribe(_) | Msg.Logged(_) | Msg.Stop => ()
        case _ => usedAt = env.now()
      // 서버를 다시 켠 판은 접속한 사람이 없으므로 먼저 멈춘다(ON11). 그 뒤에 받은 것을 처리한다.
      val pauseFirst = restored && abandoned(room)
      restored = false
      if pauseFirst then
        save(Vector(RoomEvent.Paused(env.now()))).thenRun(_ => context.self ! message)
      else process(room, message)

    private def process(room: Room, message: Msg): Result =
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
          if command == LobbyCommand.Leave && room.started then leave(room, token, None, replyTo)
          else
            seatOf(room, token).flatMap(lobby(room, _, command)) match
              case Left(error)   => Effect.reply(replyTo)(Left(error))
              case Right(events) => save(events).thenReply(replyTo)(_ => Right(()))

        case Msg.Leave(token, screen, replyTo) =>
          if replaced(token, screen) then Effect.reply(replyTo)(Left(RoomError.ReplacedTab))
          else if !room.started then
            seatOf(room, token).flatMap(lobby(room, _, LobbyCommand.Leave)) match
              case Left(error)   => Effect.reply(replyTo)(Left(error))
              case Right(events) => save(events).thenReply(replyTo)(_ => Right(()))
          else leave(room, token, screen, replyTo)

        case Msg.Act(token, hand, turn, action, replyTo, screen, claimed) =>
          seatOf(room, token) match
            case Left(error) => Effect.reply(replyTo)(Left(error))
            // 남의 자리 이름으로 보낸 행동. 토큰이 그 자리의 것이 아니다.
            case Right(seat) if claimed.exists(_ != seat) =>
              Effect.reply(replyTo)(Left(RoomError.InvalidToken))
            case Right(_) if replaced(token, screen) =>
              Effect.reply(replyTo)(Left(RoomError.ReplacedTab))
            case Right(seat) =>
              // 행동을 보낸 사람은 접속해 있다. 멈춘 판이면 이어 간 뒤에 처리한다.
              lastSeen = lastSeen.updated(seat, env.now())
              val resume = resumed(room, seat)
              val time = resume ++ elapsed(room)
              val timed = time.foldLeft(room)(_.apply(_))
              // 받은 때에 시간이 다 됐으면 늦은 행동이다(ON09).
              if due(timed, 0).contains(seat) then
                save(time ++ Room.forced(timed, seat))
                  .thenReply(replyTo)(_ => Left(RoomError.TooLate))
              else
                Room.act(timed, seat, hand, turn, action) match
                  case Left(error) if resume.isEmpty => Effect.reply(replyTo)(Left(error))
                  case Left(error)   => save(resume).thenReply(replyTo)(_ => Left(error))
                  case Right(events) => save(time ++ events).thenReply(replyTo)(_ => Right(()))

        case Msg.Return(token, replyTo) =>
          seatOf(room, token) match
            case Left(error) => Effect.reply(replyTo)(Left(error))
            case Right(seat) =>
              save(Room.comeBack(room, seat)).thenReply(replyTo)(_ => Right(()))

        case Msg.Tick => tick(room)

        case Msg.Subscribe(token, screen, replyTo, order) =>
          seatOf(room, token) match
            case Left(error) => Effect.reply(replyTo)(Left(error))
            case Right(seat) => subscribe(room, hashToken(token), seat, screen, order, replyTo)

        case Msg.Signal(screen) =>
          screens.get(screen).flatMap(s => room.seatOf(s.tokenHash)).fold(Effect.none) { seat =>
            val back = !connected(seat)
            lastSeen = lastSeen.updated(seat, env.now())
            // 끊겼다가 신호가 다시 오면 다시 접속한 것이다.
            if back then save(arrived(room, seat)) else Effect.none
          }

        case Msg.Unsubscribe(screen) =>
          screens = screens.removed(screen)
          Effect.none

        case Msg.Stop => Effect.stop()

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

        case Msg.Script(decide, replyTo) =>
          val time = elapsed(room)
          decide(time.foldLeft(room)(_.apply(_))) match
            case Left(reason)  => Effect.reply(replyTo)(Left(reason))
            case Right(events) =>
              if events.isEmpty then Effect.reply(replyTo)(Right(()))
              else save(time ++ events).thenReply(replyTo)(_ => Right(()))

        case Msg.Inspect(replyTo) =>
          val now = elapsed(room).foldLeft(room)(_.apply(_))
          Effect.reply(replyTo)(Inspection(room, now, connectedSeats(room)))

        case Msg.Logged(failure) =>
          failure.foreach(context.log.error("핸드 기록을 쓰지 못했습니다", _))
          Effect.none

    private def save(events: Vector[RoomEvent]) =
      Effect
        .persist[RoomEvent, Room](events)
        .thenRun { (next: Room) =>
          if events.exists(isTiming) then since = env.now()
          // 시작할 때는 모두 접속한 것으로 보고 15초를 기다린다.
          if events.exists { case RoomEvent.Started(_) => true; case _ => false } then
            next.remainingHumans
              .filterNot(seat => env.stage.exists(_.absent(seat)))
              .foreach(seat => lastSeen = lastSeen.updated(seat, env.now()))
          if events.contains(RoomEvent.Game(poker.engine.Event.HandEnded)) then writeHand(next)
          scheduleNext(next)
          scheduleBot(next)
          broadcast(next)
        }

    private def connected(seat: Int): Boolean =
      lastSeen.get(seat).exists(env.now() - _ < Room.DisconnectMillis)

    private def connectedSeats(room: Room): Set[Int] =
      room.seats.collect { case (seat, player) if !player.bot && connected(seat) => seat }.toSet

    /** 같은 자리를 나중에 연 탭이 가져갔는지(ON08). 화면 없이 온 요청은 해당이 없다. */
    private def replaced(token: String, screen: Option[ActorRef[String]]): Boolean =
      screen.exists(s => !screens.get(s).exists(_.tokenHash == hashToken(token)))

    /** 멈춘 판에 탈락하지 않은 사람이 돌아오면 이어 간다. 30분이 지났으면 중단한다(ON11). */
    private def resumed(room: Room, seat: Int): Vector[RoomEvent] =
      room.pausedAt.filter(_ => room.remainingHumans.exists(_ == seat)).toVector.map { at =>
        if env.now() - at >= Room.AbortMillis then RoomEvent.Aborted else RoomEvent.Resumed
      }

    /** 다시 접속함. 자리 비움이 풀리고 멈춘 판은 이어 간다. */
    private def arrived(room: Room, seat: Int): Vector[RoomEvent] =
      resumed(room, seat) ++ Room.comeBack(room, seat)

    private def subscribe(
        room: Room,
        tokenHash: String,
        seat: Int,
        screen: ActorRef[String],
        order: Option[Long],
        replyTo: ActorRef[Either[RoomError, Int]]
    ): Result =
      // 재생이 끝난 방은 첫 화면이 열릴 때부터 실제 시간이 흐른다.
      if env.stage.exists(_.open()) then
        startTicking()
        scheduleNext(room)
        scheduleBot(room)
      val holder = screens.find((ref, s) => s.tokenHash == tokenHash && ref != screen)
      // 다시 접속하는 탭보다 뒤에 연 탭이 자리를 갖고 있으면 물러난다. 두 탭이 서로 밀어내지 않는다.
      if order.exists(mine => holder.exists(_._2.order > mine)) then
        screen ! ReplacedMessage
        Effect.reply(replyTo)(Right(seat))
      else
        val mine = order.getOrElse(env.now().max(lastOrder + 1))
        lastOrder = lastOrder.max(mine)
        holder.foreach { (old, _) =>
          old ! ReplacedMessage
          screens = screens.removed(old)
        }
        screens = screens.updated(screen, Screen(tokenHash, mine))
        context.watchWith(screen, Msg.Unsubscribe(screen))
        lastSeen = lastSeen.updated(seat, env.now())
        screen ! ujson.write(ujson.Obj("type" -> "welcome", "order" -> mine.toDouble))
        val back = arrived(room, seat)
        if back.isEmpty then
          screen ! viewOf(room, seat)
          // 다른 화면에는 접속 표시가 바뀐 것을 알린다.
          if connectedSeats(room) != toldConnected then broadcast(room)
          Effect.reply(replyTo)(Right(seat))
        else save(back).thenReply(replyTo)(_ => Right(seat))

    private def leave(
        room: Room,
        token: String,
        screen: Option[ActorRef[String]],
        replyTo: ActorRef[Either[RoomError, Unit]]
    ): Result =
      seatOf(room, token) match
        case Left(error) => Effect.reply(replyTo)(Left(error))
        case Right(seat) =>
          screens =
            screens.filterNot((ref, s) => screen.contains(ref) || s.tokenHash == hashToken(token))
          // 누른 순간부터 접속하지 않은 것이다(ON11).
          lastSeen = lastSeen.removed(seat)
          val away = Room.walkOut(room, seat)
          val time = if away.isEmpty then Vector.empty else elapsed(room)
          val next = (time ++ away).foldLeft(room)(_.apply(_))
          val pause =
            if abandoned(next) then
              (if time.isEmpty then elapsed(next) else Vector.empty) :+ RoomEvent.Paused(env.now())
            else Vector.empty
          val events = time ++ away ++ pause
          if events.isEmpty then
            broadcast(room)
            Effect.reply(replyTo)(Right(()))
          else save(events).thenReply(replyTo)(_ => Right(()))

    /** 탈락하지 않은 사람이 있는데 아무도 접속해 있지 않은 판(ON11) */
    private def abandoned(room: Room): Boolean =
      room.running && room.remainingHumans.nonEmpty && !room.remainingHumans.exists(connected)

    /** 시간이 지나 일어나는 일: 신호 보내기, 끊김 표시, 멈춤과 중단, 시간 초과, 빈 방 정리 */
    private def tick(room: Room): Result =
      val now = env.now()
      if now - pingedAt >= PingMillis then
        pingedAt = now
        screens.keys.foreach(_ ! PingMessage)
      cleanUp(room).getOrElse {
        if room.pausedAt.exists(now - _ >= Room.AbortMillis) then save(Vector(RoomEvent.Aborted))
        else
          // 끊김으로 표시되는 때보다 시간이 먼저 끝났으면 초과를 먼저 처리한다. 겹치면 멈춤이 먼저다(ON11).
          due(room, now - since).filter(seat =>
            !abandoned(room) || endedBeforeGone(room, seat)
          ) match
            case Some(seat) =>
              val time = elapsed(room)
              save(time ++ Room.forced(time.foldLeft(room)(_.apply(_)), seat))
            case None if abandoned(room) =>
              save(elapsed(room) :+ RoomEvent.Paused(now))
            case None =>
              if connectedSeats(room) != toldConnected then broadcast(room)
              Effect.none
      }

    private def endedBeforeGone(room: Room, seat: Int): Boolean =
      val ended = since + room.turnRemainingMillis + room.extraMillis(seat)
      val gone = room.remainingHumans.flatMap(lastSeen.get).maxOption
      gone.exists(last => ended < last + Room.DisconnectMillis)

    /** 화면이 없는 방을 정리한다. 진행 중이거나 멈춘 판은 그대로 둔다. */
    private def cleanUp(room: Room): Option[Result] =
      val unused = env.now() - usedAt
      if screens.nonEmpty || unused < IdleMillis then None
      else if !room.created || room.game.finished || room.aborted then
        usedAt = env.now()
        idle(context.self)
        Some(Effect.none)
      else if !room.started && unused >= Room.AbortMillis then Some(save(Vector(RoomEvent.Closed)))
      else None

    private def viewOf(room: Room, seat: Int): String =
      ujson.write(
        SeatView.of(code, room, seat, (env.now() - since).max(0), connectedSeats(room))
      )

    /** 화면마다 그 자리에서 보이는 전체 상태를 보낸다. 자리가 없어진 화면에는 알린다. */
    private def broadcast(room: Room): Unit =
      toldConnected = connectedSeats(room)
      screens.foreach { (screen, held) =>
        room.seatOf(held.tokenHash) match
          case Some(seat) => screen ! viewOf(room, seat)
          case None       =>
            screen ! ujson.write(ujson.Obj("type" -> "error", "reason" -> "INVALID_TOKEN"))
      }

    private def isTiming(event: RoomEvent): Boolean =
      event match
        case RoomEvent.Started(_)                               => true
        case RoomEvent.Game(_: poker.engine.Event.TimeAdvanced) => true
        case RoomEvent.TurnSpent(_)                             => true
        case RoomEvent.Resumed                                  => true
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
      if !env.held && room.betweenHands && !timers.isTimerActive(Msg.NextHand) then
        val pause = if room.humanDealt then Replay.pauseMillis(room, env.handPauseMillis) else 0
        timers.startSingleTimer(Msg.NextHand, Msg.NextHand, pause.millis)

    private def scheduleBot(room: Room): Unit =
      if !env.held && botToAct(room).isDefined && !timers.isTimerActive(Msg.BotTurn) then
        val (min, max) = env.botDelayMillis
        val delay = if humansOut(room) || max <= 0 then 0L else env.dice.between(min, max)
        timers.startSingleTimer(Msg.BotTurn, Msg.BotTurn, delay.millis)

    private def botToAct(room: Room): Option[Int] =
      room.toAct.filter(room.seats.get(_).exists(_.bot))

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
