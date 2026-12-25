package poker.scenario

import poker.engine.*

/** 상태 하나에서 게임 상태만으로는 알 수 없는 값. 재생하는 쪽이 정한다.
  *
  * @param toAct
  *   차례인 자리. 끝났거나 중단됐으면 없다.
  * @param ranks
  *   중단됐으면 없다.
  */
final case class Seating(
    status: String,
    toAct: Option[Int],
    turnRemainingSec: Option[Int],
    extraTimeSec: Iterable[(Int, Int)],
    away: Iterable[Int],
    connected: Iterable[Int],
    ranks: Option[Map[Int, Int]]
)

/** 시나리오 형식 5절의 재생 기록. 엔진의 재생과 서버의 테스트 모드가 함께 쓴다. */
object Record:

  def file(
      attempts: Vector[(String, ujson.Value)],
      marks: Vector[(String, ujson.Value)],
      hands: Vector[ujson.Value]
  ): ujson.Obj =
    ujson.Obj("attempts" -> obj(attempts), "marks" -> obj(marks), "hands" -> ujson.Arr.from(hands))

  /** `attempts`의 답 하나. 거절 이유가 없으면 받아들인 것이다. */
  def answer(reason: Option[String]): ujson.Obj =
    ujson.Obj(
      "accepted" -> ujson.Bool(reason.isEmpty),
      "reason" -> reason.fold[ujson.Value](ujson.Null)(ujson.Str(_))
    )

  /** `marks`의 상태 하나. 핸드가 끝난 뒤에는 그 핸드의 자리, 보드, 손패를 그대로 보여 준다. 첫 핸드를 시작한 뒤에 부른다. */
  def state(state: GameState, seating: Seating): ujson.Obj =
    val hand = state.hand.get
    val clock = state.clock.get
    ujson.Obj(
      "status" -> seating.status,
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
      "toAct" -> optional(seating.toAct)(num),
      "legal" -> optional(seating.toAct.flatMap(Betting.legalActions(state, _)))(legal),
      "turnRemainingSec" -> optional(seating.turnRemainingSec)(num),
      "extraTimeSec" -> bySeat(seating.extraTimeSec)(num),
      "folded" -> seatList(hand.folded.toVector.sorted),
      "away" -> seatList(seating.away.toVector.sorted),
      "connected" -> seatList(seating.connected.toVector.sorted),
      "shown" -> seatList(hand.shown.sorted),
      "ranks" -> optional(seating.ranks)(bySeat(_)(num)),
      "handOver" -> ujson.Bool(hand.over)
    )

  /** `hands`의 항목 하나. `events`는 그 핸드의 모든 이벤트이고 `state`는 끝난 뒤의 상태다. */
  def hand(state: GameState, events: Vector[Event]): ujson.Obj =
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

  private def optional[A](value: Option[A])(json: A => ujson.Value): ujson.Value =
    value.fold[ujson.Value](ujson.Null)(json)
