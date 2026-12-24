package poker.server

import org.apache.pekko.actor.typed.{ActorRef, Behavior}
import org.apache.pekko.actor.typed.scaladsl.Behaviors

/** 방에 시키는 일. 사람이 보낸 명령은 자리 토큰의 해시로 누구인지 정한다. */
enum LobbyCommand:
  case AddBot
  case RemoveBot(seat: Int)
  case Leave
  case Start

/** 새 자리와 그 자리의 토큰. 토큰은 이때 한 번만 밖에 나간다. */
final case class Ticket(code: String, seat: Int, token: String)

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
    case Get(replyTo: ActorRef[Either[RoomError, Room]])

  /** 토너먼트 하나를 액터 하나가 맡는다. */
  def apply(code: String, dice: Dice): Behavior[Msg] = running(code, dice, Room.empty)

  private def running(code: String, dice: Dice, room: Room): Behavior[Msg] =
    Behaviors.receiveMessage:
      case Msg.Create(levelMinutes, nickname, quick, replyTo) =>
        val token = dice.token()
        val made =
          for
            created <- Room.create(room, levelMinutes)
            withRoom = created.foldLeft(room)(_.apply(_))
            joined <- Room.join(withRoom, nickname, hashToken(token))
            withHost = joined.foldLeft(withRoom)(_.apply(_))
            started <- if quick then quickStart(withHost, dice) else Right(withHost)
          yield started
        replyTo ! made.map(next => Ticket(code, next.seatOf(hashToken(token)).get, token))
        made.fold(_ => Behaviors.same, running(code, dice, _))

      case Msg.Join(nickname, replyTo) =>
        val token = dice.token()
        val joined = Room.join(room, nickname, hashToken(token))
        val next = joined.map(_.foldLeft(room)(_.apply(_)))
        replyTo ! next.map(r => Ticket(code, r.seatOf(hashToken(token)).get, token))
        next.fold(_ => Behaviors.same, running(code, dice, _))

      case Msg.Lobby(token, command, replyTo) =>
        val decided =
          if !room.created then Left(RoomError.RoomNotFound)
          else
            room
              .seatOf(hashToken(token))
              .toRight(RoomError.InvalidToken)
              .flatMap(decide(room, _, command, dice))
        replyTo ! decided.map(_ => ())
        decided.fold(_ => Behaviors.same, ev => running(code, dice, ev.foldLeft(room)(_.apply(_))))

      case Msg.Get(replyTo) =>
        replyTo ! Either.cond(room.created, room, RoomError.RoomNotFound)
        Behaviors.same

  private def decide(room: Room, seat: Int, command: LobbyCommand, dice: Dice): Room.Decision =
    command match
      case LobbyCommand.AddBot           => Room.addBot(room, seat)
      case LobbyCommand.RemoveBot(other) => Room.removeBot(room, seat, other)
      case LobbyCommand.Leave            => Room.leave(room, seat)
      case LobbyCommand.Start            => start(room, seat, dice)

  private def start(room: Room, seat: Int, dice: Dice): Room.Decision =
    val button = if room.seats.isEmpty then 1 else dice.pick(room.seats.keys.toVector)
    Room.start(room, seat, dice.seed(), button, dice.deck())

  /** "혼자 바로 시작": 사람 1명과 봇 3명 */
  private def quickStart(room: Room, dice: Dice): Either[RoomError, Room] =
    val host = room.host.get
    val filled = (1 to 3).foldLeft[Either[RoomError, Room]](Right(room)) { (current, _) =>
      current.flatMap(r => Room.addBot(r, host).map(_.foldLeft(r)(_.apply(_))))
    }
    filled.flatMap(r => start(r, host, dice).map(_.foldLeft(r)(_.apply(_))))
