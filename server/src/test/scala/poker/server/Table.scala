package poker.server

import java.util.concurrent.atomic.AtomicLong

import scala.concurrent.duration.*
import scala.util.{Failure, Success, Try}

import org.apache.pekko.actor.testkit.typed.scaladsl.{ActorTestKit, TestProbe}
import org.apache.pekko.actor.typed.ActorRef

import poker.engine.*

/** 가짜 시계로 움직이는 방 하나. 시간은 `after`로만 흐르고 실제로 기다리지 않는다. 사람은 모두 화면 하나로 접속해 있고, `after`는 접속한 자리의 신호를 보낸
  * 뒤 방이 살피게 한다. `drop`한 자리는 신호가 오지 않는다.
  */
final class TestTable(
    kit: ActorTestKit,
    code: String,
    humans: Int,
    dice: Dice = Dice(),
    bots: Int = 0,
    start: Boolean = true
):
  import TournamentActor.Msg

  val clock = AtomicLong(1_000_000L)
  val handLog = MemoryHandLog()
  val env = Env(
    dice,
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
    (1 to bots).foreach(_ =>
      ask[Either[RoomError, Unit]](Msg.Lobby(host.token, LobbyCommand.AddBot, _))
    )
    if start then ask[Either[RoomError, Unit]](Msg.Lobby(host.token, LobbyCommand.Start, _))
    (host +: others).map(t => t.seat -> t.token).toMap

  /** 신호를 보내는 화면. 자리마다 가장 최근에 붙인 것 */
  var screens: Map[Int, TestProbe[String]] = Map.empty
  tokens.keys.toVector.sorted.foreach(connect(_))

  /** 새 탭을 연다. `order`를 주면 앞서 그 번호를 받은 탭이 다시 접속하는 것이다. */
  def connect(seat: Int, order: Option[Long] = None): TestProbe[String] =
    val probe = kit.createTestProbe[String]()
    val answer = ask[Either[RoomError, Int]](Msg.Subscribe(tokens(seat), probe.ref, _, order))
    assert(answer.isRight, answer.toString)
    screens = screens.updated(seat, probe)
    probe

  /** 그 자리의 신호가 끊긴다. */
  def drop(seat: Int): Unit = screens = screens.removed(seat)

  /** 그 화면이 지금까지 받은 메시지 */
  def messages(probe: TestProbe[String]): Vector[ujson.Value] =
    state: Unit // 앞서 보낸 것을 방이 모두 처리한 뒤에 읽는다.
    var got = Vector.empty[ujson.Value]
    var more = true
    while more do
      Try(probe.receiveMessage(20.millis)) match
        case Success(text) => got :+= ujson.read(text)
        case Failure(_)    => more = false
    got

  def signal(): Unit = screens.values.foreach(p => room ! Msg.Signal(p.ref))

  def state: Room = ask[Either[RoomError, Room]](Msg.Get(_)).toOption.get

  def toAct: Int = Betting.toAct(state.game).get

  /** 시간이 흐른 뒤 방이 살피게 한다. */
  def after(millis: Long): Room =
    clock.addAndGet(millis)
    signal()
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
    signal()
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
    screens = Map.empty
    room = kit.spawn(TournamentActor(code, env))
