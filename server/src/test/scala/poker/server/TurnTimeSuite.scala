package poker.server

import scala.concurrent.Await
import scala.concurrent.duration.*

import org.apache.pekko.actor.testkit.typed.scaladsl.{ActorTestKit, FishingOutcomes}

import poker.engine.*

/** 제한 시간, 추가 시간, 자리 비움(ON01~ON04). 시계는 시험이 움직인다. */
class TurnTimeSuite extends munit.FunSuite:
  import TournamentActor.Msg

  private val kit = ActorTestKit("turn-time-test", TestConfig.memory)

  override def afterAll(): Unit = kit.shutdownTestKit()

  private def actionsOf(room: Room): Vector[(Int, Action)] =
    room.handEvents.collect { case Event.PlayerActed(seat, action, _) => seat -> action }

  test("ON01 40초 만에 콜하면 추가 시간이 50초 남는다"):
    val table = TestTable(kit, "ONAAAA", 2)
    val seat = table.toAct
    table.clock.addAndGet(40_000)
    assertEquals(table.act(seat, Action.Call), Right(()))
    assertEquals(table.state.extraMillis(seat), 50_000L)
    // 다음 사람의 30초는 새로 센다.
    assertEquals(table.state.turnRemainingMillis, 30_000L)
    val view = SeatView.of("ONAAAA", table.state, seat, 0)
    assertEquals(view("hand")("turnRemainingMs").num, 30_000.0)
    assertEquals(
      view("seats").arr.find(_("seat").num == seat).get("extraMs").num,
      50_000.0
    )

  test("ON01 차례의 30초와 추가 시간은 흐른 만큼 줄어 보이고, 추가 시간까지 다 써야 끝난다"):
    val table = TestTable(kit, "ONAABB", 2)
    val seat = table.toAct
    val during = SeatView.of("ONAABB", table.state, seat, 45_000)
    assertEquals(during("hand")("turnRemainingMs").num, 0.0)
    assertEquals(during("seats").arr.find(_("seat").num == seat).get("extraMs").num, 45_000.0)
    val almost = table.after(89_999)
    assertEquals(Betting.toAct(almost.game), Some(seat))
    assert(actionsOf(almost).isEmpty)
    assertEquals(table.after(1).handNumber, 2)

  test("ON02 베팅을 받은 채 시간이 끝나면 폴드하고, 체크할 수 있으면 체크한다"):
    val table = TestTable(kit, "ONBBBB", 2)
    val first = table.toAct
    // 프리플랍의 스몰 블라인드는 콜할 칩이 있어 폴드다.
    val folded = table.timeOut()
    assertEquals(folded.handNumber, 2)
    val hands = Await.result(table.handLog.actions("ONBBBB", 1), 5.seconds)
    assertEquals(hands.map(a => a("action").str -> a("auto").str), Vector("fold" -> "timeout"))
    assertEquals(hands.head("seat").num.toInt, first)
    // 다음 핸드의 스몰 블라인드가 콜하면 빅 블라인드는 체크할 수 있다.
    table.callOrCheck()
    assertEquals(table.toAct, first)
    val checked = table.timeOut()
    assertEquals(checked.game.hand.get.street, Street.Flop)
    assert(!checked.game.hand.get.folded(first))

  test("ON03 두 번 이어서 초과하면 자리 비움이 되고, 자리 비움인 빅 블라인드는 체크로 플랍을 본다"):
    val table = TestTable(kit, "ONCCCC", 2)
    val absent = table.toAct
    table.timeOut() // 첫 번째: 폴드
    table.callOrCheck()
    assertEquals(table.toAct, absent)
    val flop = table.timeOut() // 두 번째: 체크
    assert(flop.away(absent))
    // 플랍에서는 자리 비움인 자리가 먼저일 수 있다. 시간을 쓰지 않고 바로 체크한다.
    var room = table.after(0)
    var steps = 0
    while room.handNumber == 2 && steps < 20 do
      if Betting.toAct(room.game).contains(absent) then room = table.after(0)
      else
        table.callOrCheck()
        room = table.state
      steps += 1
    // 3번 핸드는 자리 비움인 자리가 스몰 블라인드라 곧바로 폴드한다.
    room = table.after(0)
    assertEquals(room.handNumber, 4)
    // 4번 핸드의 빅 블라인드. 상대가 콜하면 바로 체크해 플랍을 본다.
    assertEquals(room.game.hand.get.positions.bigBlind, absent)
    table.callOrCheck()
    room = table.after(0)
    assertEquals(room.game.hand.get.street, Street.Flop)
    assert(room.game.hand.get.players.contains(absent))
    assert(!room.game.hand.get.folded(absent))

  test("ON03 사이에 직접 행동하면 횟수를 0부터 다시 센다"):
    val table = TestTable(kit, "ONCCDD", 2)
    val seat = table.toAct
    table.timeOut()
    table.callOrCheck() // 상대
    table.callOrCheck() // seat이 직접 체크
    assertEquals(table.state.timeouts.get(seat), None)
    var room = table.state
    while Betting.toAct(room.game).exists(_ != seat) do
      table.callOrCheck()
      room = table.state
    val again = table.timeOut()
    assert(!again.away(seat))
    assertEquals(again.timeouts.get(seat), Some(1))

  test("ON03 돌아오기를 누르면 풀리고, 다시 접속해도 풀린다"):
    val table = TestTable(kit, "ONCCEE", 2)
    val seat = table.toAct
    def goAway(): Unit =
      var room = table.state
      var steps = 0
      while !room.away(seat) && steps < 20 do
        if Betting.toAct(room.game).contains(seat) then table.timeOut()
        else table.callOrCheck()
        room = table.state
        steps += 1
      assert(room.away(seat))
    goAway()
    val returned =
      table.ask[Either[RoomError, Unit]](Msg.Return(table.tokens(seat), _))
    assertEquals(returned, Right(()))
    assert(!table.state.away(seat))
    goAway()
    val screen = table.connect(seat)
    assert(!table.state.away(seat))
    val view = screen
      .fishForMessage(5.seconds) { text =>
        if ujson.read(text)("type").str == "state" then FishingOutcomes.complete
        else FishingOutcomes.continueAndIgnore
      }
      .last
    assertEquals(
      ujson.read(view)("seats").arr.find(_("seat").num == seat).get("away").bool,
      false
    )

  test("ON04 자리에 없는 사람도 카드를 받고, 차례 전에 돌아오면 그대로 행동한다"):
    val table = TestTable(kit, "ONDDDD", 2)
    val waiting = 3 - table.toAct
    table.drop(waiting)
    table.after(16_000)
    // 끊긴 자리도 카드를 받았고 패가 살아 있다.
    val hand = table.state.game.hand.get
    assertEquals(hand.secrets.holeCards.keySet, Set(1, 2))
    assert(hand.folded.isEmpty)
    table.callOrCheck()
    table.connect(waiting)
    assertEquals(table.toAct, waiting)
    assertEquals(table.act(waiting, Action.Check), Right(()))

  test("ON09 시간이 끝난 뒤에 받은 행동은 TOO_LATE이고 폴드로 처리한다"):
    val table = TestTable(kit, "ONEEEE", 2)
    val seat = table.toAct
    table.clock.addAndGet(90_000)
    assertEquals(table.act(seat, Action.Call), Left(RoomError.TooLate))
    assertEquals(table.settled().handNumber, 2)

  test("차례의 남은 시간과 추가 시간은 저장돼, 방을 되살려도 같다"):
    val table = TestTable(kit, "ONFFFF", 3)
    val first = table.toAct
    table.clock.addAndGet(50_000)
    table.callOrCheck()
    val before = table.state
    assertEquals(before.extraMillis(first), 40_000L)
    table.restart()
    val after = table.state
    // 되살린 판은 접속한 사람이 없어 멈춘다(ON11). 그 밖에는 같다.
    assert(after.pausedAt.isDefined)
    assertEquals(after.copy(pausedAt = None), before)
