package poker.server

import scala.concurrent.duration.*

import org.apache.pekko.actor.testkit.typed.scaladsl.{ActorTestKit, TestProbe}
import org.apache.pekko.actor.typed.ActorRef

import poker.engine.*

/** 끊김, 재접속, 두 탭, 나가기, 접속한 사람 0명(ON05~ON11). 시계는 시험이 움직인다. */
class ConnectionSuite extends munit.FunSuite:
  import TournamentActor.Msg

  private val kit = ActorTestKit("connection-test", TestConfig.memory)

  override def afterAll(): Unit = kit.shutdownTestKit()

  /** 첫 버튼은 1번이고 덱의 앞은 정한 카드다. */
  private def rigged(top: String): Dice = new Dice():
    private val cards = top.split(' ').toVector.map(Card.parse(_).get)
    override def deck(): Vector[Card] = cards ++ Deck.standard.filterNot(cards.contains)
    override def pick[A](items: Vector[A]): A = items.head

  private def lastState(table: TestTable, probe: TestProbe[String]): ujson.Value =
    table.messages(probe).filter(_("type").str == "state").last

  private def seatIn(view: ujson.Value, seat: Int): ujson.Value =
    view("seats").arr.find(_("seat").num == seat).get

  private def actWith(
      table: TestTable,
      seat: Int,
      action: Action,
      screen: TestProbe[String]
  ): Either[RoomError, Unit] =
    val now = table.state
    table.ask[Either[RoomError, Unit]](
      Msg.Act(table.tokens(seat), now.handNumber, now.turnNumber, action, _, Some(screen.ref))
    )

  private def leave(table: TestTable, seat: Int): Either[RoomError, Unit] =
    table.signal()
    val screen = table.screens(seat)
    val answer = table.ask[Either[RoomError, Unit]](
      Msg.Leave(table.tokens(seat), Some(screen.ref), _)
    )
    table.drop(seat)
    answer

  test("ON05 15초 동안 신호가 없으면 끊김으로 표시하고, 차례의 30초는 멈추지 않는다"):
    val table = TestTable(kit, "ONEAAA", 2)
    val gone = table.toAct
    val other = 3 - gone
    table.drop(gone)
    table.after(14_999)
    table.connect(other): Unit
    assertEquals(seatIn(lastState(table, table.screens(other)), gone)("connected").bool, true)
    table.after(1)
    val marked = lastState(table, table.screens(other))
    assertEquals(seatIn(marked, gone)("connected").bool, false)
    assertEquals(marked("hand")("turnRemainingMs").num, 15_000.0)
    // 30초와 추가 시간 60초가 그대로 흘러 끝난다.
    val done = table.after(75_000)
    assertEquals(done.handNumber, 2)

  test("ON06 올인한 뒤에 끊겨도 진행하고, 이기면 칩을 받는다"):
    val table = TestTable(kit, "ONFAAA", 2, rigged("7c As 2d Ah Kd 9s 8h 5c Jd"))
    assertEquals(table.act(1, Action.Raise(3000)), Right(()))
    table.drop(1)
    table.after(16_000)
    assertEquals(table.act(2, Action.Call), Right(()))
    val done = table.state
    assert(done.game.finished)
    assertEquals(done.game.stacks(1), 6000)

  test("ON07 10초 남았을 때 돌아오면 10초부터 이어지고, 내 카드와 보드와 팟이 그대로다"):
    val table = TestTable(kit, "ONGAAA", 2)
    table.callOrCheck()
    table.callOrCheck() // 플랍
    val seat = table.toAct
    val before = lastState(table, table.screens(seat))
    table.drop(seat)
    table.after(20_000)
    val back = lastState(table, table.connect(seat))
    assertEquals(back("you").num.toInt, seat)
    assertEquals(back("hand")("turnRemainingMs").num, 10_000.0)
    assertEquals(seatIn(back, seat)("cards"), seatIn(before, seat)("cards"))
    assertEquals(back("hand")("board"), before("hand")("board"))
    assertEquals(back("hand")("pot"), before("hand")("pot"))

  test("ON08 나중에 연 탭만 유효하고, 앞 탭의 콜은 거절하며, 앞 탭이 다시 접속해도 밀어내지 않는다"):
    val table = TestTable(kit, "ONHAAA", 2)
    val seat = table.toAct
    val first = table.screens(seat)
    val order = table.messages(first).find(_("type").str == "welcome").get("order").num.toLong
    val second = table.connect(seat)
    assert(table.messages(first).exists(_("type").str == "replaced"))
    assertEquals(actWith(table, seat, Action.Call, first), Left(RoomError.ReplacedTab))
    val again = kit.createTestProbe[String]()
    table.ask[Either[RoomError, Int]](
      Msg.Subscribe(table.tokens(seat), again.ref, _, Some(order))
    )
    assertEquals(table.messages(again).map(_("type").str), Vector("replaced"))
    assert(!table.messages(second).exists(_("type").str == "replaced"))
    assertEquals(actWith(table, seat, Action.Call, second), Right(()))

  test("ON08 뒤에 연 탭이 먼저 다시 접속했어도 앞 탭의 번호로는 가져가지 못한다"):
    val table = TestTable(kit, "ONHABB", 2)
    def order(probe: TestProbe[String]) =
      table.messages(probe).find(_("type").str == "welcome").get("order").num.toLong
    val older = order(table.screens(1))
    val newer = order(table.connect(1))
    assert(newer > older)
    table.restart()
    // 서버를 다시 켜면 누가 갖고 있었는지 모른다. 앞 탭이 먼저 와도 뒤에 연 탭이 가져간다.
    val oldAgain = table.connect(1, Some(older))
    val newAgain = table.connect(1, Some(newer))
    assert(table.messages(oldAgain).exists(_("type").str == "replaced"))
    assert(!table.messages(newAgain).exists(_("type").str == "replaced"))

  test("ON09 같은 차례의 콜을 두 번 보내면 한 번만 처리한다"):
    val table = TestTable(kit, "ONIAAA", 2)
    val seat = table.toAct
    val (hand, turn) = (table.state.handNumber, table.state.turnNumber)
    def call() = table.ask[Either[RoomError, Unit]](
      Msg.Act(table.tokens(seat), hand, turn, Action.Call, _)
    )
    assertEquals(call(), Right(()))
    assertEquals(call(), Left(RoomError.TooLate))
    assertEquals(table.state.handEvents.count(_.isInstanceOf[Event.PlayerActed]), 1)

  test("ON10 나가면 자리 비움이 되어 블라인드를 계속 내고, 자기 자리 링크로 돌아올 수 있다"):
    val table = TestTable(kit, "ONJAAA", 3)
    val gone = table.toAct
    assertEquals(leave(table, gone), Right(()))
    assert(table.state.away(gone))
    var room = table.after(0)
    var blinds = 0
    var steps = 0
    while blinds == 0 && steps < 40 do
      if Betting.toAct(room.game).contains(gone) then room = table.after(0)
      else
        table.callOrCheck()
        room = table.state
      blinds = room.handEvents.count {
        case Event.BlindPosted(seat, _, _) => seat == gone && room.handNumber > 1
        case _                             => false
      }
      steps += 1
    assert(blinds > 0)
    table.connect(gone)
    assert(!table.state.away(gone))

  test("ON11 접속한 사람이 없으면 멈춰 봇도 진행하지 않고, 돌아오면 30초를 새로 세고 저장된 값부터 잇는다"):
    val table = TestTable(kit, "ONKAAA", 1, rigged("7c As 2d Ah"), bots = 1)
    // 1번이 버튼이자 스몰 블라인드라 먼저다.
    assertEquals(table.toAct, 1)
    table.after(40_000)
    table.drop(1)
    assert(table.after(14_999).pausedAt.isEmpty)
    val paused = table.after(1)
    assert(paused.pausedAt.isDefined)
    assertEquals(paused.extraMillis(1), 35_000L)
    val level = paused.game.clock.get.remainingMillis
    assertEquals(level, 300_000L - 55_000L)
    val still = table.after(10 * 60_000)
    assertEquals(still.handEvents, paused.handEvents)
    assertEquals(still.game.clock.get.remainingMillis, level)
    val view = lastState(table, table.connect(1))
    assertEquals(view("paused").bool, false)
    assertEquals(view("hand")("turnRemainingMs").num, 30_000.0)
    assertEquals(seatIn(view, 1)("extraMs").num, 35_000.0)
    assertEquals(view("level")("remainingMs").num, level.toDouble)

  test("ON11 30분이 지나면 순위 없이 중단됨으로 끝낸다"):
    val table = TestTable(kit, "ONKBBB", 2)
    table.drop(1)
    table.drop(2)
    assert(table.after(15_000).pausedAt.isDefined)
    assert(!table.after(30 * 60_000 - 1).aborted)
    val aborted = table.after(1)
    assert(aborted.aborted)
    val view = lastState(table, table.connect(1))
    assert(view("aborted").bool)
    assertEquals(view("ranks").obj.size, 0)
    assertEquals(table.act(1, Action.Call), Left(RoomError.NotYourTurn))

  test("ON11 서버를 다시 켜도 멈추고, 30분 뒤에는 중단된다"):
    val table = TestTable(kit, "ONKCCC", 2)
    table.restart()
    assert(table.state.pausedAt.isDefined)
    assert(table.after(30 * 60_000).aborted)

  test("ON11 마지막 사람이 자기 차례에 나가면 폴드하지 않고 바로 멈춘다"):
    val table = TestTable(kit, "ONKDDD", 1, rigged("7c As 2d Ah"), bots = 1)
    assertEquals(table.toAct, 1)
    assertEquals(leave(table, 1), Right(()))
    val room = table.after(5_000)
    assert(room.pausedAt.isDefined)
    assertEquals(Betting.toAct(room.game), Some(1))
    assert(!room.game.hand.get.folded(1))
    table.connect(1)
    assert(!table.state.away(1))
    assert(table.state.pausedAt.isEmpty)

  test("ON11 올인해 칩이 0인 사람은 탈락하기 전에는 세므로 그 사람이 접속해 있으면 멈추지 않는다"):
    val table = TestTable(kit, "ONKEEE", 3, rigged("4c 7c As 4d 2d Ah"))
    assertEquals(table.toAct, 1)
    assertEquals(table.act(1, Action.Raise(3000)), Right(()))
    table.drop(2)
    table.drop(3)
    assert(table.after(20_000).pausedAt.isEmpty)

  test("ON11 탈락한 뒤 구경하는 사람은 접속해 있어도 세지 않는다"):
    val table = TestTable(kit, "ONKFFF", 3, rigged("4c 7c As 4d 2d Ah Kd 9s 8h 5c Jd"))
    assertEquals(table.act(1, Action.Raise(3000)), Right(()))
    assertEquals(table.act(2, Action.Fold), Right(()))
    assertEquals(table.act(3, Action.Call), Right(()))
    assertEquals(table.settled().game.ranks.keySet, Set(3))
    table.drop(1)
    table.drop(2)
    assert(table.after(16_000).pausedAt.isDefined)
    table.connect(3)
    assert(table.state.pausedAt.isDefined)

  test("시작하지 않은 빈 방은 30분 뒤에 없는 방이 되고, 할 일이 없는 액터는 끈다"):
    val table = TestTable(kit, "IDLEAA", 1, start = false)
    table.screens.values.foreach(probe => table.room ! Msg.Unsubscribe(probe.ref))
    table.clock.addAndGet(30 * 60_000)
    table.room ! Msg.Tick
    assertEquals(
      table.ask[Either[RoomError, Room]](Msg.Get(_)),
      Left(RoomError.RoomNotFound)
    )

    // 없는 방을 조회한 액터
    val idle = kit.createTestProbe[ActorRef[Msg]]()
    var now = 0L
    val env = table.env.copy(now = () => now)
    val missing = kit.spawn(TournamentActor("NOROOM", env, idle.ref ! _))
    val answer = kit.createTestProbe[Either[RoomError, Room]]()
    missing ! Msg.Get(answer.ref)
    assertEquals(answer.receiveMessage(5.seconds), Left(RoomError.RoomNotFound))
    now = 10_000L
    missing ! Msg.Tick
    assertEquals(idle.receiveMessage(5.seconds), missing)
    missing ! Msg.Stop
    idle.expectTerminated(missing, 5.seconds)
