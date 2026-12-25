package poker.server

import scala.concurrent.Future
import scala.concurrent.duration.*

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.scaladsl.AskPattern.*
import org.apache.pekko.util.Timeout

import poker.engine.Action

/** 방 코드마다 액터 하나를 두고 그리로 보낸다. 할 일이 없는 방의 액터는 끄고, 다음 요청이 오면 저장된 기록으로 다시 켠다. */
object Rooms:
  sealed trait Command
  final case class Deliver(code: String, message: TournamentActor.Msg) extends Command

  /** 방의 액터가 할 일이 없다고 알림 */
  final case class Passivate(code: String, room: ActorRef[TournamentActor.Msg]) extends Command

  /** 방의 액터를 끄고 메모리의 상태를 버린다. 다음 요청이 저장된 기록에서 되살린다. 테스트 모드의 `serverRestart`가 쓴다. */
  final case class Restart(code: String, replyTo: ActorRef[Done]) extends Command
  private final case class Stopped(code: String) extends Command

  def apply(
      room: (String, ActorRef[TournamentActor.Msg] => Unit) => Behavior[TournamentActor.Msg]
  ): Behavior[Command] =
    Behaviors.setup: context =>
      var rooms = Map.empty[String, ActorRef[TournamentActor.Msg]]
      // 끄는 중인 방으로 온 메시지. 다 꺼진 뒤에 새 액터로 보낸다.
      var waiting = Map.empty[String, Vector[TournamentActor.Msg]]
      var spawned = 0
      var restarting = Map.empty[String, ActorRef[Done]]

      def stop(code: String, child: ActorRef[TournamentActor.Msg]): Unit =
        rooms = rooms.removed(code)
        waiting = waiting.updated(code, Vector.empty)
        context.watchWith(child, Stopped(code))
        // 앞서 보낸 메시지를 모두 처리한 뒤에 멈춘다.
        child ! TournamentActor.Msg.Stop

      def send(code: String, message: TournamentActor.Msg): Unit =
        waiting.get(code) match
          case Some(queued) => waiting = waiting.updated(code, queued :+ message)
          case None         =>
            val child = rooms.getOrElse(
              code, {
                spawned += 1
                val idle =
                  (self: ActorRef[TournamentActor.Msg]) => context.self ! Passivate(code, self)
                val made = context.spawn(room(code, idle), s"room-$code-$spawned")
                rooms = rooms.updated(code, made)
                made
              }
            )
            child ! message

      Behaviors.receiveMessage:
        case Deliver(code, message) =>
          send(code, message)
          Behaviors.same
        case Passivate(code, idle) =>
          if rooms.get(code).contains(idle) then stop(code, idle)
          Behaviors.same
        case Restart(code, replyTo) =>
          rooms.get(code) match
            case Some(child) =>
              restarting = restarting.updated(code, replyTo)
              stop(code, child)
            case None => replyTo ! Done
          Behaviors.same
        case Stopped(code) =>
          val queued = waiting.getOrElse(code, Vector.empty)
          waiting = waiting.removed(code)
          restarting.get(code).foreach(_ ! Done)
          restarting = restarting.removed(code)
          queued.foreach(send(code, _))
          Behaviors.same

/** 바깥(HTTP, WebSocket)에서 방에 묻는 곳 */
final class RoomService(val ref: ActorRef[Rooms.Command], dice: Dice, handLog: HandLog)(using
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
      action: Action,
      screen: ActorRef[String],
      claimed: Option[Int]
  ): Future[Either[RoomError, Unit]] =
    existing(code)(c => ask(c, Msg.Act(token, hand, turn, action, _, Some(screen), claimed)))

  def leave(
      code: String,
      token: String,
      screen: ActorRef[String]
  ): Future[Either[RoomError, Unit]] =
    existing(code)(c => ask(c, Msg.Leave(token, Some(screen), _)))

  /** 화면에서 신호가 옴(ON05). 답은 없다. */
  def signal(code: String, screen: ActorRef[String]): Unit =
    ref ! Rooms.Deliver(code.toUpperCase(java.util.Locale.ROOT), Msg.Signal(screen))

  def comeBack(code: String, token: String): Future[Either[RoomError, Unit]] =
    existing(code)(c => ask(c, Msg.Return(token, _)))

  def subscribe(
      code: String,
      token: String,
      screen: ActorRef[String],
      order: Option[Long]
  ): Future[Either[RoomError, Int]] =
    existing(code)(c => ask(c, Msg.Subscribe(token, screen, _, order)))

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
    ref.ask[A](reply => Rooms.Deliver(code, message(reply)))
