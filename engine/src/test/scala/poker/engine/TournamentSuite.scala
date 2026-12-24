package poker.engine

import Action.*
import Fixtures.*

class TournamentSuite extends munit.FunSuite:

  private def act(state: GameState, actions: (Int, Action)*): GameState =
    run(state, actions.map(Command.Act(_, _))*)

  test("R04 핸드 도중에 레벨 시간이 끝나면 그 핸드는 원래 블라인드로, 다음 핸드부터 새 블라인드를 쓴다"):
    val start = startHand(Map(1 -> 1000, 2 -> 1000, 3 -> 1000))
    val later = run(start, Command.Advance(200_000))
    assertEquals(later.clock.map(c => (c.level, c.remainingMillis)), Some((3, 160_000L)))
    assertEquals(hand(later).blinds, Blinds(50, 100))
    val flop = act(later, 1 -> Call, 2 -> Call, 3 -> Check)
    assertEquals(Betting.legalActions(flop, 2).flatMap(_.bet).map(_.min), Some(100))
    val next = run(act(flop, 2 -> Bet(100), 3 -> Fold, 1 -> Fold), nextHand)
    assertEquals(hand(next).blinds, Blinds(75, 150))

  test("R04 한 핸드 동안 두 레벨이 지나면 다음 핸드는 그때의 레벨로 시작한다"):
    val clock = LevelClock(2, 180_000, 180_000)
    assertEquals(clock.advance(360_000), LevelClock(4, 180_000, 180_000))
    assertEquals(LevelClock(11, 180_000, 1_000).advance(2_000), LevelClock(11, 180_000, 179_000))

  test("R21 가장 먼저 탈락한 사람이 마지막 순위이고 한 명이 남으면 끝난다"):
    // 4번이 100 올인하고 BB인 3번만 남아 AA로 이긴다.
    val start =
      deal(Map(1 -> 1000, 2 -> 1000, 3 -> 1000, 4 -> 100), "Kc As 7h 2c Kd Ah 2d 3c 9s Ts Jd 4c 5h")
    val state = act(start, 4 -> Call, 1 -> Fold, 2 -> Fold)
    assertEquals(state.stacks(4), 0)
    assertEquals(state.ranks, Map(4 -> 4))
    assert(!state.finished)

  test("R22 같은 핸드에서 함께 탈락하면 시작할 때 칩이 많던 사람이 위이고 같으면 공동 순위다"):
    // 3번이 AA로 두 사람을 모두 이긴다. 버튼 3, SB 1, BB 2.
    def showdown(a: Int, b: Int): GameState =
      val start =
        deal(Map(1 -> a, 2 -> b, 3 -> 3000), "2c 4d As 3c 5d Ah 9s Ts Jd Kc 7h", button = 3)
      act(start, 3 -> Raise(1000), 1 -> Call, 2 -> Call)

    val differ = showdown(800, 500)
    assertEquals(differ.ranks, Map(1 -> 2, 2 -> 3, 3 -> 1))
    assert(differ.finished)
    assertEquals(showdown(500, 500).ranks, Map(1 -> 2, 2 -> 2, 3 -> 1))

  private def nextHand = Command.StartHand(Deck.standard, None)
