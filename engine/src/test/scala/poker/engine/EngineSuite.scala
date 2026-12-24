package poker.engine

import Fixtures.*

class EngineSuite extends munit.FunSuite:

  private val stacks = Map(1 -> 1000, 2 -> 1000, 3 -> 1000)

  test("이벤트만으로 같은 상태가 되살아나고 칩의 합은 그대로다"):
    val seat = Command.SeatPlayers(stacks)
    val commands = List(
      seat,
      Command.StartHand(Deck.standard, 2, Some(1)),
      Command.Act(1, Action.Call),
      Command.Act(2, Action.Call),
      Command.Act(3, Action.Check)
    )
    val (state, events) =
      commands.foldLeft((GameState.empty, Vector.empty[Event])) { case ((state, log), command) =>
        val events = Engine.decide(state, command).toOption.get
        (Engine.replay(events, state), log ++ events)
      }
    assertEquals(Engine.replay(events), state)
    assertEquals(state.totalChips, 3000)

  test("차례가 아니면 거절하고, 핸드 중에는 다음 핸드를 나누지 않는다"):
    val state = startHand(stacks)
    assertEquals(
      Engine.decide(state, Command.Act(2, Action.Call)),
      Left(Rejection.NotYourTurn)
    )
    assertEquals(
      Engine.decide(state, Command.StartHand(Deck.standard, 2, None)),
      Left(Rejection.HandInProgress)
    )

  test("잘못된 자리, 덱, 버튼은 거절한다"):
    val seated = run(GameState.empty, Command.SeatPlayers(stacks))
    assertEquals(
      Engine.decide(GameState.empty, Command.SeatPlayers(Map(1 -> 100, 2 -> 0))),
      Left(Rejection.InvalidSeats)
    )
    assertEquals(
      Engine.decide(seated, Command.StartHand(Deck.standard.take(9), 2, Some(1))),
      Left(Rejection.InvalidDeck)
    )
    assertEquals(
      Engine.decide(seated, Command.StartHand(Deck.standard, 2, Some(5))),
      Left(Rejection.InvalidButton)
    )
