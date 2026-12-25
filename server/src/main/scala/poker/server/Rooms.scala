package poker.server

import scala.concurrent.Future
import scala.concurrent.duration.*

import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.scaladsl.AskPattern.*
import org.apache.pekko.util.Timeout

import poker.engine.Action

/** 방 코드마다 액터 하나를 두고 그리로 보낸다. */
object Rooms:
  final case class Deliver(code: String, message: TournamentActor.Msg)

  def apply(room: String => Behavior[TournamentActor.Msg]): Behavior[Deliver] =
    Behaviors.setup: context =>
      Behaviors.receiveMessage: deliver =>
        val name = s"room-${deliver.code}"
        val child = context
          .child(name)
          .map(_.asInstanceOf[ActorRef[TournamentActor.Msg]])
          .getOrElse(context.spawn(room(deliver.code), name))
        child ! deliver.message
        Behaviors.same

/** 바깥(HTTP, WebSocket)에서 방에 묻는 곳 */
final class RoomService(rooms: ActorRef[Rooms.Deliver], dice: Dice, handLog: HandLog)(using
    system: ActorSystem[?]
):
  import TournamentActor.Msg

  private given Timeout = Timeout(5.seconds)
  private val Code = "[A-Z0-9]{6}".r

  def create(
      nickname: String,
      levelMinutes: Int,
      quick: Boolean
  ): Future[Either[RoomError, Ticket]] =
    val code = dice.roomCode()
    ask[Either[RoomError, Ticket]](code, Msg.Create(levelMinutes, nickname, quick, _))
      .flatMap {
        // 코드가 겹치면 다른 코드로 다시 만든다.
        case Left(RoomError.RoomExists) => create(nickname, levelMinutes, quick)
        case other                      => Future.successful(other)
      }(using system.executionContext)

  def join(code: String, nickname: String): Future[Either[RoomError, Ticket]] =
    existing(code)(c => ask(c, Msg.Join(nickname, _)))

  def lobby(code: String, token: String, command: LobbyCommand): Future[Either[RoomError, Unit]] =
    existing(code)(c => ask(c, Msg.Lobby(token, command, _)))

  def act(
      code: String,
      token: String,
      hand: Int,
      turn: Int,
      action: Action
  ): Future[Either[RoomError, Unit]] =
    existing(code)(c => ask(c, Msg.Act(token, hand, turn, action, _)))

  def comeBack(code: String, token: String): Future[Either[RoomError, Unit]] =
    existing(code)(c => ask(c, Msg.Return(token, _)))

  def subscribe(
      code: String,
      token: String,
      screen: ActorRef[String]
  ): Future[Either[RoomError, Int]] =
    existing(code)(c => ask(c, Msg.Subscribe(token, screen, _)))

  /** 핸드 목록. 없는 방이면 빈 목록이다. */
  def hands(code: String): Future[Vector[ujson.Value]] =
    handLog.hands(code.toUpperCase(java.util.Locale.ROOT))

  def actions(code: String, hand: Int): Future[Vector[ujson.Value]] =
    handLog.actions(code.toUpperCase(java.util.Locale.ROOT), hand)

  def get(code: String): Future[Either[RoomError, Room]] =
    existing(code)(c => ask(c, Msg.Get(_)))

  private def existing[A](code: String)(
      run: String => Future[Either[RoomError, A]]
  ): Future[Either[RoomError, A]] =
    code.toUpperCase(java.util.Locale.ROOT) match
      case valid @ Code() => run(valid)
      case _              => Future.successful(Left(RoomError.RoomNotFound))

  private def ask[A](code: String, message: ActorRef[A] => Msg): Future[A] =
    rooms.ask[A](reply => Rooms.Deliver(code, message(reply)))
