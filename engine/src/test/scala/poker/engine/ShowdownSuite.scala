package poker.engine

import Action.*
import Fixtures.*

class ShowdownSuite extends munit.FunSuite:

  /** 행동을 차례로 넣고 마지막 상태와 모든 이벤트를 돌려준다. */
  private def play(state: GameState, actions: (Int, Action)*): (GameState, Vector[Event]) =
    actions.foldLeft((state, Vector.empty[Event])) { case ((state, log), (seat, action)) =>
      val events = Engine.decide(state, Command.Act(seat, action)).toOption.get
      (Engine.replay(events, state), log ++ events)
    }

  private def awards(events: Vector[Event]): Vector[(Int, Int, Vector[Payout])] =
    events.collect { case Event.PotAwarded(pot, amount, _, winners) => (pot, amount, winners) }

  test("R12 콜되지 않은 600은 팟을 나누기 전에 돌려준다"):
    val start = deal(Map(1 -> 3000, 2 -> 500), "As Kd Ah Qd 2c 7h 9d Js 3c")
    val (state, events) =
      play(start, 1 -> Call, 2 -> Check, 2 -> Check, 1 -> Bet(1000), 2 -> Call)
    assert(events.contains(Event.BetReturned(1, 600)))
    assertEquals(awards(events), Vector((0, 1000, Vector(Payout(2, 1000)))))
    assertEquals(state.stacks, Map(1 -> 2500, 2 -> 1000))
    assert(hand(state).over)

  test("R14 마지막 사이드팟부터 팟마다 승자를 정하고 동점인 팟만 나눈다"):
    // A=1, B=2, C=3, D=4(100을 내고 폴드)
    val start =
      deal(
        Map(1 -> 500, 2 -> 1200, 3 -> 3000, 4 -> 1000),
        "As Ks Kh 4d Ah Qh Qs 5d 2c 7d 9h Js 3c",
        button = 4
      )
    val (state, events) =
      play(start, 3 -> Call, 4 -> Call, 1 -> Raise(500), 2 -> Raise(1200), 3 -> Call, 4 -> Fold)
    assertEquals(
      awards(events),
      Vector(
        (1, 1400, Vector(Payout(2, 700), Payout(3, 700))),
        (0, 1600, Vector(Payout(1, 1600)))
      )
    )
    assertEquals(state.stacks, Map(1 -> 1600, 2 -> 700, 3 -> 2500, 4 -> 900))
    assertEquals(state.totalChips, 5700)

  test("R15 남는 칩은 버튼의 왼쪽에서 가까운 승자부터 한 개씩 준다"):
    assertEquals(
      Showdown.split(200, Set(1, 5, 6), button = 3),
      Vector(Payout(5, 67), Payout(6, 67), Payout(1, 66))
    )

  test("R17 올인이 있으면 베팅이 모두 끝난 뒤 남은 패를 모두 공개하고 보드를 연다"):
    val start = startHand(Map(1 -> 400, 2 -> 3000, 3 -> 3000), button = 3)
    val (flop, _) =
      play(start, 3 -> Call, 1 -> Call, 2 -> Check, 1 -> Bet(300), 2 -> Call, 3 -> Call)
    assertEquals(hand(flop).shown, Vector.empty)
    val (state, events) = play(flop, 2 -> Check, 3 -> Check, 2 -> Check, 3 -> Check)
    assert(events.exists { case Event.AllInRevealed(hands) => hands.size == 3; case _ => false })
    assertEquals(hand(state).shown.toSet, Set(1, 2, 3))
    assertEquals(hand(state).mucked, Vector.empty)

  test("R18 리버의 마지막 공격자부터 공개하고 지는 패는 버린다"):
    // B=2, D=3, A=1
    val start =
      deal(Map(1 -> 1000, 2 -> 1000, 3 -> 1000), "Kh Kd 7s 9c 3c 8d Ks 9d 5h 6c 2s")
    val checks = Seq(2 -> Check, 3 -> Check, 1 -> Check)
    val (river, _) = play(start, (Seq(1 -> Call, 2 -> Call, 3 -> Check) ++ checks ++ checks)*)
    val (state, events) = play(river, 2 -> Bet(100), 3 -> Call, 1 -> Call)
    assertEquals(hand(state).shown, Vector(2, 1))
    assertEquals(hand(state).mucked, Vector(3))
    assertEquals(awards(events), Vector((0, 600, Vector(Payout(1, 600)))))

  test("R19 한 명만 남으면 패와 남은 보드를 보이지 않고 팟을 가져간다"):
    val start = startHand(Map(1 -> 1000, 2 -> 1000, 3 -> 1000))
    val checks = Seq(2 -> Check, 3 -> Check, 1 -> Check)
    val (turn, _) = play(start, (Seq(1 -> Call, 2 -> Call, 3 -> Check) ++ checks)*)
    val (state, _) = play(turn, 2 -> Bet(100), 3 -> Fold, 1 -> Fold)
    assertEquals(hand(state).board.size, 4)
    assertEquals(hand(state).shown, Vector.empty)
    assertEquals(state.stacks, Map(1 -> 900, 2 -> 1200, 3 -> 900))

  test("R20 보드가 가장 높은 패면 모두 공개하고 똑같이 나눈다"):
    val start = deal(Map(1 -> 1000, 2 -> 1000), "2c 3c 2d 3d Ts Js Qs Ks As")
    val checks = Seq(2 -> Check, 1 -> Check)
    val (state, _) = play(start, (Seq(1 -> Call, 2 -> Check) ++ checks ++ checks ++ checks)*)
    assertEquals(hand(state).shown.toSet, Set(1, 2))
    assertEquals(state.stacks, Map(1 -> 1000, 2 -> 1000))
