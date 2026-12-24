package poker.engine

import Action.*
import Fixtures.*

class BettingSuite extends munit.FunSuite:

  private def act(state: GameState, actions: (Int, Action)*): GameState =
    run(state, actions.map(Command.Act(_, _))*)

  private def legal(state: GameState, seat: Int): LegalActions =
    Betting.legalActions(state, seat).get

  private def reject(state: GameState, seat: Int, action: Action): Rejection =
    Engine.decide(state, Command.Act(seat, action)).left.toOption.get

  /** 50/100에서 모두 100에 콜하고 플랍을 연 상태. 버튼은 마지막 자리라 1번부터 행동한다. */
  private def limpedFlop(stacks: Int*): GameState =
    val seats = stacks.indices.map(_ + 1)
    val start = startHand(seats.zip(stacks).toMap, button = seats.last)
    val calls = seats.drop(2).map(_ -> Call) :+ (1 -> Call)
    act(start, (calls :+ (2 -> Check))*)

  test("R03 모자란 빅 블라인드 올인이면 최소 레이즈는 블라인드를 다 낸 것으로 계산한다"):
    val state = startHand(Map(1 -> 1000, 2 -> 1000, 3 -> 30), level = 1)
    assertEquals(legal(state, 1).callTo, Some(50))
    assertEquals(legal(state, 1).raiseTo.map(_.min), Some(100))

  test("R06 첫 베팅은 빅 블라인드 이상이고 스택이 적으면 올인만 된다"):
    val flop = limpedFlop(1000, 1000, 1000)
    assertEquals(reject(flop, 1, Bet(60)), Rejection.BelowMinimum)
    assertEquals(legal(flop, 1).bet, Some(AmountRange(100, 900)))
    val short = limpedFlop(160, 1000, 1000)
    assertEquals(legal(short, 1).bet, Some(AmountRange(60, 60)))
    assertEquals(hand(act(short, 1 -> Bet(60))).currentBet, 60)

  test("R07 다음 레이즈는 가장 큰 완전한 폭 이상이고 모자란 올인은 폭을 바꾸지 않는다"):
    val start = startHand(Map(1 -> 1000, 2 -> 1000, 3 -> 1000))
    assertEquals(legal(act(start, 1 -> Raise(300)), 2).raiseTo.map(_.min), Some(500))
    val short = startHand(Map(1 -> 150, 2 -> 1000, 3 -> 1000))
    assertEquals(legal(act(short, 1 -> Raise(150)), 2).raiseTo.map(_.min), Some(250))

  test("R08 쌓인 올인이 폭 이상이면 다시 레이즈할 수 있고 모자라면 콜이나 폴드만 된다"):
    // A=1, B=2(125), C=3, D=4(200), E=5
    val flop = limpedFlop(1000, 225, 1000, 300, 1000)
    val back =
      act(flop, 1 -> Bet(100), 2 -> Raise(125), 3 -> Call, 4 -> Raise(200), 5 -> Call)
    assertEquals(legal(back, 1).raiseTo.map(_.min), Some(300))
    val c = act(back, 1 -> Call)
    assertEquals(legal(c, 3).raiseTo, None)
    assertEquals(legal(c, 3).callTo, Some(200))
    assertEquals(reject(c, 3, Raise(900)), Rejection.IllegalAction)

  test("R09 빅 블라인드보다 적은 첫 올인 뒤의 레이즈는 그 금액에 빅 블라인드를 더한 값부터다"):
    // A=1, B=2(올인 60), C=3, D=4(올인 120)
    val flop = limpedFlop(1000, 160, 1000, 220)
    val bet = act(flop, 1 -> Check, 2 -> Bet(60))
    assertEquals(legal(bet, 3).callTo, Some(60))
    assertEquals(legal(bet, 3).raiseTo.map(_.min), Some(160))
    val called = act(bet, 3 -> Call, 4 -> Fold)
    assertEquals(legal(called, 1).raiseTo, None)
    val raised = act(bet, 3 -> Raise(160), 4 -> Fold)
    assertEquals(legal(raised, 1).raiseTo.map(_.min), Some(260))
    val stacked = act(bet, 3 -> Call, 4 -> Raise(120))
    assertEquals(legal(stacked, 1).raiseTo.map(_.min), Some(220))

  test("R10 상대가 모두 올인이면 콜이나 폴드만 되고, 콜하면 보드를 끝까지 연다"):
    val start = startHand(Map(1 -> 800, 2 -> 3000))
    val facing = act(start, 1 -> Raise(800))
    assertEquals(
      legal(facing, 2),
      LegalActions(fold = true, check = false, callTo = Some(800), bet = None, raiseTo = None)
    )
    val called = act(facing, 2 -> Call)
    assertEquals(Betting.toAct(called), None)
    assertEquals(hand(called).board.size, 5)

  test("R11 체크할 수 있으면 폴드할 수 없다"):
    val flop = limpedFlop(1000, 1000, 1000)
    assertEquals(
      legal(flop, 1),
      LegalActions(
        fold = false,
        check = true,
        callTo = None,
        bet = Some(AmountRange(100, 900)),
        raiseTo = None
      )
    )
    assertEquals(reject(flop, 1, Fold), Rejection.IllegalAction)

  test("금액의 거절 이유는 칩 부족, 최소 미달 순서로 정한다"):
    val flop = limpedFlop(1000, 1000, 1000)
    assertEquals(reject(flop, 2, Bet(100)), Rejection.NotYourTurn)
    assertEquals(reject(flop, 1, Raise(200)), Rejection.IllegalAction)
    assertEquals(reject(flop, 1, Call), Rejection.IllegalAction)
    assertEquals(reject(flop, 1, Bet(901)), Rejection.InsufficientChips)
    assertEquals(reject(flop, 1, Bet(0)), Rejection.BelowMinimum)
    val facing = act(flop, 1 -> Bet(300))
    assertEquals(reject(facing, 2, Raise(599)), Rejection.BelowMinimum)
    assertEquals(reject(facing, 2, Bet(600)), Rejection.IllegalAction)
