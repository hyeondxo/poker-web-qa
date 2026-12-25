package poker.server

import java.util.concurrent.atomic.AtomicLong

import scala.concurrent.duration.*

import org.apache.pekko.actor.testkit.typed.scaladsl.ActorTestKit
import org.apache.pekko.actor.typed.ActorRef

import poker.engine.*

/** 가짜 시계로 움직이는 방 하나. 시간은 `after`로만 흐르고 실제로 기다리지 않는다. */
final class TestTable(kit: ActorTestKit, code: String, humans: Int):
  import TournamentActor.Msg

  val clock = AtomicLong(1_000_000L)
  val handLog = MemoryHandLog()
  val env = Env(
    Dice(),
    handLog,
    handPauseMillis = 0,
    botDelayMillis = (0, 0),
    now = () => clock.get(),
    tickMillis = 0
  )
  var room: ActorRef[Msg] = kit.spawn(TournamentActor(code, env))

  def ask[A](message: ActorRef[A] => Msg): A =
    val probe = kit.createTestProbe[A]()
    room ! message(probe.ref)
    probe.receiveMessage(5.seconds)

  val tokens: Map[Int, String] =
    val host = ask[Either[RoomError, Ticket]](Msg.Create(5, "사람1", false, _)).toOption.get
    val others =
      (2 to humans).map(n => ask[Either[RoomError, Ticket]](Msg.Join(s"사람$n", _)).toOption.get)
    ask[Either[RoomError, Unit]](Msg.Lobby(host.token, LobbyCommand.Start, _))
    (host +: others).map(t => t.seat -> t.token).toMap

  def state: Room = ask[Either[RoomError, Room]](Msg.Get(_)).toOption.get

  def toAct: Int = Betting.toAct(state.game).get

  /** 시간이 흐른 뒤 방이 살피게 한다. */
  def after(millis: Long): Room =
    clock.addAndGet(millis)
    room ! Msg.Tick
    settled()

  /** 핸드 사이의 타이머(0초)가 지나간 상태 */
  def settled(): Room =
    var value = state
    var tries = 0
    while value.betweenHands && tries < 200 do
      Thread.sleep(5)
      value = state
      tries += 1
    value

  def act(seat: Int, action: Action): Either[RoomError, Unit] =
    val now = state
    ask[Either[RoomError, Unit]](
      Msg.Act(tokens(seat), now.handNumber, now.turnNumber, action, _)
    )

  /** 차례인 사람이 콜하거나 체크한다. */
  def callOrCheck(): Unit =
    val now = state
    val seat = Betting.toAct(now.game).get
    val action =
      if Betting.legalActions(now.game, seat).get.check then Action.Check else Action.Call
    assertOk(act(seat, action))
    settled(): Unit

  private def assertOk(result: Either[RoomError, Unit]): Unit =
    assert(result.isRight, result.toString)

  /** 지금 차례의 사람이 시간을 다 쓴다. */
  def timeOut(): Room =
    val now = state
    val seat = Betting.toAct(now.game).get
    after(now.turnRemainingMillis + now.extraMillis(seat))

  def restart(): Unit =
    kit.stop(room)
    room = kit.spawn(TournamentActor(code, env))
