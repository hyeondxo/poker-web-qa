package poker.engine

/** 테스트에서 핸드를 만들고 진행하는 도구 */
object Fixtures:

  /** 명령을 차례로 넣는다. 거절되면 테스트를 실패시킨다. */
  def run(state: GameState, commands: Command*): GameState =
    commands.foldLeft(state) { (current, command) =>
      Engine.decide(current, command) match
        case Right(events) => Engine.replay(events, current)
        case Left(reason)  => throw new AssertionError(s"$command 거절: $reason")
    }

  def startHand(stacks: Map[Int, Int], button: Int = 1, level: Int = 2): GameState =
    run(
      GameState.empty,
      Command.SeatPlayers(stacks),
      Command.StartHand(Deck.standard, level, Some(button))
    )

  def hand(state: GameState): HandState = state.hand.get
