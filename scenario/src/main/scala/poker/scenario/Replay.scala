package poker.scenario

import poker.engine.*

/** 시나리오를 엔진에서 재생해 5절의 기록을 만든다. 같은 파일이면 언제나 같은 기록이 나온다. */
object Replay:

  private final case class Progress(
      state: GameState,
      handEvents: Vector[Event],
      attempts: Vector[(String, ujson.Value)],
      marks: Vector[(String, ujson.Value)],
      hands: Vector[ujson.Value]
  )

  private type Result = Either[String, Progress]

  def run(scenario: Scenario): Either[String, ujson.Obj] =
    val seatCommand = Command.SeatPlayers(
      scenario.seats.map(s => s.seat -> s.stack).toMap,
      scenario.level,
      scenario.levelDurationSec,
      Some(scenario.levelRemainingSec)
    )
    val seated = send(
      Progress(GameState.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty),
      scenario,
      seatCommand,
      "seats"
    )

    val played = scenario.hands.zipWithIndex.foldLeft(seated) { case (done, (hand, i)) =>
      done.flatMap(playHand(_, scenario, hand, i))
    }

    played.map { progress =>
      val marks = progress.marks :+ (Scenario.EndMark -> snapshot(progress.state, scenario))
      Record.file(progress.attempts, marks, progress.hands)
    }

  private def playHand(
      progress: Progress,
      scenario: Scenario,
      hand: HandEntry,
      index: Int
  ): Result =
    val where = s"hands[$index]"
    // 적지 않은 카드는 남은 카드를 정해진 순서로 이어 붙인다.
    val deck = hand.deck ++ Deck.standard.filterNot(hand.deck.contains)
    val button = Option.when(index == 0)(scenario.button)
    val started =
      if progress.state.hand.exists(!_.over) then Left(s"$where: 앞 핸드가 끝나지 않았습니다")
      else
        send(
          progress.copy(handEvents = Vector.empty),
          scenario,
          Command.StartHand(deck, button),
          where
        )

    hand.events.zipWithIndex.foldLeft(started) { case (done, (step, i)) =>
      done.flatMap { current =>
        step match
          case Step.Act(seat, action, _) =>
            send(current, scenario, Command.Act(seat, action), s"$where.events[$i]")
          case Step.Attempt(id, seat, action, _, _, _, _) =>
            Right(attempt(current, scenario, id, Command.Act(seat, action)))
          case Step.Advance(seconds) =>
            send(current, scenario, Command.Advance(seconds * 1000L), s"$where.events[$i]")
          case Step.Mark(name) =>
            Right(
              current.copy(marks = current.marks :+ (name -> snapshot(current.state, scenario)))
            )
          case other => Left(s"$where.events[$i]: $other 는 서버에서만 재생합니다")
      }
    }

  /** 받아들여져야 하는 명령. 거절되면 재생을 멈춘다. */
  private def send(
      progress: Progress,
      scenario: Scenario,
      command: Command,
      where: String
  ): Result =
    Engine
      .decide(progress.state, command)
      .left
      .map(reason => s"$where: 거절됨 (${code(reason)})")
      .map(accept(progress, scenario, _))

  private def attempt(
      progress: Progress,
      scenario: Scenario,
      id: String,
      command: Command
  ): Progress =
    val (next, reason) = Engine.decide(progress.state, command) match
      case Right(events)  => (accept(progress, scenario, events), None)
      case Left(rejected) => (progress, Some(code(rejected)))
    next.copy(attempts = next.attempts :+ (id -> Record.answer(reason)))

  private def accept(progress: Progress, scenario: Scenario, events: Vector[Event]): Progress =
    val state = Engine.replay(events, progress.state)
    val handEvents = progress.handEvents ++ events
    val finished =
      Option.when(events.contains(Event.HandEnded))(Record.hand(state, handEvents))
    progress.copy(state = state, handEvents = handEvents, hands = progress.hands ++ finished)

  /** 5절의 거절 코드. 행동이 아닌 명령의 거절은 엔진의 이름을 그대로 적는다. */
  private def code(rejection: Rejection): String =
    rejection match
      case Rejection.NotYourTurn       => "NOT_YOUR_TURN"
      case Rejection.IllegalAction     => "ILLEGAL_ACTION"
      case Rejection.InsufficientChips => "INSUFFICIENT_CHIPS"
      case Rejection.BelowMinimum      => "BELOW_MINIMUM"
      case other                       => other.toString

  /** `marks`의 상태 하나. 제한 시간과 접속은 엔진에 없어 파일의 값을 그대로 적는다. */
  private def snapshot(state: GameState, scenario: Scenario): ujson.Value =
    Record.state(
      state,
      Seating(
        status = if state.finished then "finished" else "running",
        toAct = Betting.toAct(state),
        turnRemainingSec = None,
        extraTimeSec = scenario.seats.map(s => s.seat -> s.extraTimeSec),
        away = Vector.empty,
        connected = scenario.seats.filter(s => s.human && s.connected).map(_.seat),
        ranks = Some(state.ranks)
      )
    )
