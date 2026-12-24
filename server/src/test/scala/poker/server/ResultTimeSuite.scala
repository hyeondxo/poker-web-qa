package poker.server

import scala.concurrent.duration.*

import org.apache.pekko.actor.testkit.typed.scaladsl.ActorTestKit
import org.apache.pekko.actor.typed.ActorRef

import poker.engine.*

/** 핸드가 끝난 뒤 다음 핸드까지 기다리는 시간. 화면이 결과를 나눠 보여 주는 시간과 같은 값에서 나온다. */
class ResultTimeSuite extends munit.FunSuite:
  import TournamentActor.Msg

  private def after(room: Room, decision: Room.Decision): Room =
    decision.fold(error => fail(error.code), _.foldLeft(room)(_.apply(_)))

  private def headsUp(actions: Action*): Room =
    var room = after(Room.empty, Room.create(Room.empty, 3))
    for name <- List("가", "나") do room = after(room, Room.join(room, name, name))
    room = after(room, Room.start(room, 1, 1L, 1, Dice().deck()))
    actions.foldLeft(room) { (current, action) =>
      val seat = Betting.toAct(current.game).get
      after(current, Room.act(current, seat, current.handNumber, current.turnNumber, action))
    }

  private def replay(room: Room): ujson.Value =
    SeatView.of("ABC234", room, 1, 0)("hand")("replay")

  test("프리플랍 올인은 보드 세 번과 분배를 나눠 보이고, 그 시간이 끝난 뒤 3초 이상 기다린다"):
    val room = headsUp(Action.Raise(3000), Action.Call)
    val events = SeatView.of("ABC234", room, 1, 0)("hand")("events").arr
    val shown = replay(room)("cuts").arr.map(c => events(c.num.toInt)("type").str).toList
    assertEquals(shown, List("street", "street", "street", "award"))
    assertEquals(replay(room)("stepMs").num.toInt, 700)
    assertEquals(Replay.pauseMillis(room, 4000), 4 * 700 + 4000L)
    assertEquals(Replay.pauseMillis(room, 1000), 4 * 700 + 3500L)
    assertEquals(Replay.pauseMillis(room, 0), 0L)

  test("모두 폴드한 핸드는 나눌 것이 없고 결과를 3초 이상 보인다"):
    val room = headsUp(Action.Fold)
    assertEquals(replay(room)("cuts").arr.size, 0)
    assertEquals(Replay.pauseMillis(room, 4000), 4000L)
    assertEquals(Replay.pauseMillis(room, 1), 3500L)

  test("진행 중인 핸드에는 나눌 것이 없다"):
    assert(replay(headsUp()).isNull)

  test("핸드 사이의 시간이 짧아도 다음 핸드는 결과를 본 뒤에 시작한다"):
    val kit = ActorTestKit("result-time-test", TestConfig.memory)
    try
      val env = Env(Dice(), MemoryHandLog(), handPauseMillis = 1, botDelayMillis = (0, 0))
      val room = kit.spawn(TournamentActor("PAUSEA", env))
      def ask[A](message: ActorRef[A] => Msg): A =
        val probe = kit.createTestProbe[A]()
        room ! message(probe.ref)
        probe.receiveMessage(5.seconds)
      val host = ask[Either[RoomError, Ticket]](Msg.Create(1, "가", false, _)).toOption.get
      val guest = ask[Either[RoomError, Ticket]](Msg.Join("나", _)).toOption.get
      ask[Either[RoomError, Unit]](Msg.Lobby(host.token, LobbyCommand.Start, _))
      def state = ask[Either[RoomError, Room]](Msg.Get(_)).toOption.get
      val seat = Betting.toAct(state.game).get
      val token = if seat == host.seat then host.token else guest.token
      ask[Either[RoomError, Unit]](Msg.Act(token, 1, 1, Action.Fold, _))
      Thread.sleep(2500)
      assertEquals(state.handNumber, 1)
      Thread.sleep(2000)
      assertEquals(state.handNumber, 2)
    finally kit.shutdownTestKit()
