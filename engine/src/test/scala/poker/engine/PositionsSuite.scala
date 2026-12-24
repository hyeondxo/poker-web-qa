package poker.engine

import Fixtures.*

class PositionsSuite extends munit.FunSuite:

  private def seats(positions: Positions) =
    (positions.button, positions.smallBlind, positions.bigBlind)

  test("R01 탈락한 자리를 버튼으로 쓰고 스몰 블라인드가 없는 핸드가 생긴다"):
    val first = Positions.first(Set(1, 2, 3, 4), 1)
    assertEquals(seats(first), (1, Some(2), 3))
    val second = Positions.next(first, Set(1, 2, 4))
    assertEquals(seats(second), (2, None, 4))
    val third = Positions.next(second, Set(1, 2, 4))
    assertEquals(seats(third), (3, Some(4), 1))

  test("R02 두 명이 남으면 버튼이 스몰 블라인드이고 빅 블라인드만 옮긴다"):
    val first = Positions.first(Set(1, 2, 3), 1)
    val second = Positions.next(first, Set(2, 3))
    assertEquals(seats(second), (3, Some(3), 2))
    val third = Positions.next(second, Set(2, 3))
    assertEquals(seats(third), (2, Some(2), 3))

  test("R02 헤즈업은 버튼이 프리플랍에 먼저, 플랍부터 나중에 행동한다"):
    val preflop = startHand(Map(1 -> 1000, 2 -> 1000))
    assertEquals(Betting.toAct(preflop), Some(1))
    val flop = run(preflop, Command.Act(1, Action.Call), Command.Act(2, Action.Check))
    assertEquals(hand(flop).street, Street.Flop)
    assertEquals(Betting.toAct(flop), Some(2))

  test("R03 모자란 빅 블라인드 올인도 다른 사람은 블라인드를 다 낸 것으로 콜한다"):
    val state = startHand(Map(1 -> 1000, 2 -> 1000, 3 -> 30), level = 1)
    assertEquals(state.stacks(3), 0)
    assertEquals(Betting.toAct(state), Some(1))
    assertEquals(Betting.toCall(state, 1), 50)
    val called = run(state, Command.Act(1, Action.Call))
    assertEquals(Betting.toCall(called, 2), 25)
    val flop = run(called, Command.Act(2, Action.Call))
    assertEquals(hand(flop).committed, Map(1 -> 50, 2 -> 50, 3 -> 30))

  test("R03 헤즈업에서 상대가 낸 것보다 적은 올인이면 SB는 더 행동하지 않는다"):
    val state = startHand(Map(1 -> 1000, 2 -> 30))
    assertEquals(Betting.toAct(state), None)
    assertEquals(hand(state).board.size, 5)
    // SB는 낸 50 가운데 20을 돌려받아 팟은 60이다.
    assertEquals(hand(state).committed, Map(1 -> 30, 2 -> 30))

  test("R05 프리플랍은 BB의 왼쪽부터이고 레이즈가 없으면 BB도 행동한 뒤 플랍을 연다"):
    val state = startHand(Map(1 -> 1000, 2 -> 1000, 3 -> 1000, 4 -> 1000))
    assertEquals(Betting.toAct(state), Some(4))
    val limped = run(
      state,
      Command.Act(4, Action.Call),
      Command.Act(1, Action.Call),
      Command.Act(2, Action.Call)
    )
    assertEquals(Betting.toAct(limped), Some(3))
    assertEquals(hand(limped).street, Street.Preflop)
    val flop = run(limped, Command.Act(3, Action.Check))
    assertEquals(hand(flop).street, Street.Flop)
    assertEquals(hand(flop).board.size, 3)
    assertEquals(Betting.toAct(flop), Some(2))

  test("R05 폴드한 사람은 건너뛴다"):
    val state = startHand(Map(1 -> 1000, 2 -> 1000, 3 -> 1000, 4 -> 1000))
    val flop = run(
      state,
      Command.Act(4, Action.Call),
      Command.Act(1, Action.Call),
      Command.Act(2, Action.Fold),
      Command.Act(3, Action.Check)
    )
    assertEquals(Betting.toAct(flop), Some(3))

  test("ON12 버튼의 왼쪽부터 한 장씩 두 바퀴 나누고 번 카드 없이 보드를 연다"):
    val state = startHand(Map(1 -> 1000, 2 -> 1000, 3 -> 1000))
    val deck = Deck.standard
    assertEquals(hand(state).players, Vector(2, 3, 1))
    assertEquals(hand(state).secrets.holeCards(2), Vector(deck(0), deck(3)))
    assertEquals(hand(state).secrets.holeCards(1), Vector(deck(2), deck(5)))
    val flop = run(
      state,
      Command.Act(1, Action.Call),
      Command.Act(2, Action.Call),
      Command.Act(3, Action.Check)
    )
    assertEquals(hand(flop).board, deck.slice(6, 9))

  test("ON12 헤즈업은 빅 블라인드부터 나눈다"):
    val state = startHand(Map(1 -> 1000, 2 -> 1000))
    assertEquals(hand(state).players, Vector(2, 1))
    assertEquals(hand(state).secrets.holeCards(2), Vector(Deck.standard(0), Deck.standard(2)))
