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
      ujson.Obj(
        "attempts" -> obj(progress.attempts),
        "marks" -> obj(marks),
        "hands" -> ujson.Arr.from(progress.hands)
      )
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
          case Step.Act(seat, action) =>
            send(current, scenario, Command.Act(seat, action), s"$where.events[$i]")
          case Step.Attempt(id, seat, action) =>
            Right(attempt(current, scenario, id, Command.Act(seat, action)))
          case Step.Advance(seconds) =>
            send(current, scenario, Command.Advance(seconds * 1000L), s"$where.events[$i]")
          case Step.Mark(name) =>
            Right(
              current.copy(marks = current.marks :+ (name -> snapshot(current.state, scenario)))
            )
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
      case Right(events)  => (accept(progress, scenario, events), ujson.Null)
      case Left(rejected) => (progress, ujson.Str(code(rejected)))
    val answer = ujson.Obj("accepted" -> ujson.Bool(reason.isNull), "reason" -> reason)
    next.copy(attempts = next.attempts :+ (id -> answer))

  private def accept(progress: Progress, scenario: Scenario, events: Vector[Event]): Progress =
    val state = Engine.replay(events, progress.state)
    val handEvents = progress.handEvents ++ events
    val finished =
      Option.when(events.contains(Event.HandEnded))(record(state, scenario, handEvents))
    progress.copy(state = state, handEvents = handEvents, hands = progress.hands ++ finished)

  /** 5절의 거절 코드. 행동이 아닌 명령의 거절은 엔진의 이름을 그대로 적는다. */
  private def code(rejection: Rejection): String =
    rejection match
      case Rejection.NotYourTurn       => "NOT_YOUR_TURN"
      case Rejection.IllegalAction     => "ILLEGAL_ACTION"
      case Rejection.InsufficientChips => "INSUFFICIENT_CHIPS"
      case Rejection.BelowMinimum      => "BELOW_MINIMUM"
      case other                       => other.toString

  private def obj(entries: Vector[(String, ujson.Value)]): ujson.Obj =
    val result = ujson.Obj()
    entries.foreach((key, value) => result(key) = value)
    result

  private def bySeat[A](values: Iterable[(Int, A)])(json: A => ujson.Value): ujson.Obj =
    obj(values.toVector.sortBy(_._1).map((seat, value) => seat.toString -> json(value)))

  private def num(value: Int): ujson.Value = ujson.Num(value.toDouble)
  private def seatList(seats: Iterable[Int]): ujson.Arr = ujson.Arr.from(seats.map(num))
  private def cards(values: Iterable[Card]): ujson.Arr =
    ujson.Arr.from(values.map(card => ujson.Str(card.toString)))

  private def positions(value: Positions): ujson.Obj =
    ujson.Obj(
      "button" -> num(value.button),
      "smallBlind" -> value.smallBlind.fold[ujson.Value](ujson.Null)(num),
      "bigBlind" -> num(value.bigBlind)
    )

  private def legal(value: LegalActions): ujson.Obj =
    def range(amounts: Option[AmountRange]): ujson.Value =
      amounts.fold[ujson.Value](ujson.Null) { r =>
        ujson.Obj("min" -> num(r.min), "max" -> num(r.max))
      }
    ujson.Obj(
      "fold" -> ujson.Bool(value.fold),
      "check" -> ujson.Bool(value.check),
      "callTo" -> value.callTo.fold[ujson.Value](ujson.Null)(num),
      "bet" -> range(value.bet),
      "raiseTo" -> range(value.raiseTo)
    )

  /** `marks`의 상태 하나. 핸드가 끝난 뒤에는 그 핸드의 자리, 보드, 손패를 그대로 보여 준다. */
  private def snapshot(state: GameState, scenario: Scenario): ujson.Value =
    // 언제나 앉고 첫 핸드를 시작한 뒤에 부른다.
    val hand = state.hand.get
    val clock = state.clock.get
    val toAct = Betting.toAct(state)
    ujson.Obj(
      "status" -> (if state.finished then "finished" else "running"),
      "level" -> ujson.Obj(
        "number" -> num(clock.level),
        "remainingSec" -> num((clock.remainingMillis / 1000).toInt)
      ),
      "handLevel" -> num(hand.level),
      "positions" -> positions(hand.positions),
      "street" -> hand.street.toString.toLowerCase(java.util.Locale.ROOT),
      "board" -> cards(hand.board),
      "hole" -> bySeat(hand.secrets.holeCards)(cards),
      "stacks" -> bySeat(state.stacks)(num),
      "potTotal" -> num(if hand.over then 0 else hand.committed.values.sum - hand.awarded),
      "toAct" -> toAct.fold[ujson.Value](ujson.Null)(num),
      "legal" -> toAct
        .flatMap(Betting.legalActions(state, _))
        .fold[ujson.Value](ujson.Null)(legal),
      // 제한 시간(ON01)은 아직 없다.
      "turnRemainingSec" -> ujson.Null,
      "extraTimeSec" -> bySeat(scenario.seats.map(s => s.seat -> s.extraTimeSec))(num),
      "folded" -> seatList(hand.folded.toVector.sorted),
      "away" -> ujson.Arr(),
      "connected" -> seatList(
        scenario.seats.filter(s => s.human && s.connected).map(_.seat).sorted
      ),
      "shown" -> seatList(hand.shown.sorted),
      "ranks" -> bySeat(state.ranks)(num),
      "handOver" -> ujson.Bool(hand.over)
    )

  /** `hands`의 항목 하나. `events`는 그 핸드의 모든 이벤트다. */
  private def record(state: GameState, scenario: Scenario, events: Vector[Event]): ujson.Value =
    val hand = state.hand.get
    val refunds = events.collect { case Event.BetReturned(seat, amount) =>
      ujson.Obj("seat" -> num(seat), "amount" -> num(amount))
    }
    val pots = events
      .collect { case pot: Event.PotAwarded => pot }
      .sortBy(_.pot)
      .map { pot =>
        ujson.Obj(
          "amount" -> num(pot.amount),
          "eligible" -> seatList(pot.eligible),
          "winners" -> ujson.Arr.from(pot.winners.sortBy(_.seat).map { payout =>
            ujson.Obj("seat" -> num(payout.seat), "amount" -> num(payout.amount))
          })
        )
      }
    val showOrder = events.collect { case Event.CardsShown(seat, _) => seat }
    ujson.Obj(
      "number" -> num(hand.number),
      "level" -> num(hand.level),
      "positions" -> positions(hand.positions),
      "board" -> cards(hand.board),
      "refunds" -> ujson.Arr.from(refunds),
      "pots" -> ujson.Arr.from(pots),
      "shown" -> seatList(hand.shown.sorted),
      "mucked" -> seatList(hand.mucked.sorted),
      "showOrder" -> seatList(showOrder),
      "stacks" -> bySeat(state.stacks)(num)
    )
