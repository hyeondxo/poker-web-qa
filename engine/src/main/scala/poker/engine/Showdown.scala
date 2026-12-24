package poker.engine

/** 팟에서 한 자리가 받는 금액 */
final case class Payout(seat: Int, amount: Int)

/** 베팅이 끝난 핸드를 마무리하는 규칙 */
object Showdown:

  /** 똑같이 나누고 남은 칩은 버튼의 왼쪽에서 가까운 사람부터 한 개씩 준다(R15). */
  def split(amount: Int, winners: Iterable[Int], button: Int): Vector[Payout] =
    val order = Seats.clockwiseFrom(button, winners)
    val (share, odd) = (amount / order.size, amount % order.size)
    order.zipWithIndex.map((seat, i) => Payout(seat, if i < odd then share + 1 else share))

  /** 환불, 공개, 남은 보드, 분배, 종료를 차례로 만든다. 물을 사람도 열 라운드도 없을 때 부른다. */
  private[engine] def finish(state: GameState): Vector[Event] =
    val hand = state.hand.get
    val button = hand.positions.button
    val contenders = Seats.clockwiseFrom(button, hand.contenders)
    val contested = contenders.size >= 2
    // 환불받기 전의 칩으로 올인을 본다.
    val allIn = contested && contenders.exists(state.stacks(_) == 0)

    val refund = Pots.uncalled(hand.committed)
    val committed = refund.fold(hand.committed) { r =>
      hand.committed.updated(r.seat, hand.committed(r.seat) - r.amount)
    }

    val revealed = Option.when(allIn)(
      Event.AllInRevealed(contenders.map(seat => seat -> hand.secrets.holeCards(seat)))
    )

    // 둘 이상이 남았으면 남은 보드를 끝까지 연다(R10, R17). 한 명이면 열지 않는다(R19).
    val laterStreets =
      if contested then Street.values.toVector.drop(hand.street.ordinal + 1) else Vector.empty
    val (streets, board) =
      laterStreets.foldLeft((Vector.empty[Event], hand.board)) { case ((events, board), street) =>
        val count = if street == Street.Flop then 3 else 1
        val cards = hand.secrets.deck.drop(board.size - hand.board.size).take(count)
        (events :+ Event.StreetDealt(street, cards), board ++ cards)
      }

    def value(seat: Int): HandValue =
      HandEvaluator.evaluate(hand.secrets.holeCards(seat) ++ board).value

    val showdown =
      if contested && !allIn then showInOrder(hand, contenders, value) else Vector.empty

    val awards = Pots
      .build(committed, hand.folded)
      .zipWithIndex
      .filter(_._1.amount > 0)
      .reverse // R14
      .map { (pot, index) =>
        val winners =
          if pot.eligible.size == 1 then pot.eligible
          else
            val values = pot.eligible.map(seat => seat -> value(seat))
            val best = values.map(_._2).max
            values.filter(_._2 == best).map(_._1)
        Event.PotAwarded(index, pot.amount, pot.eligible, split(pot.amount, winners, button))
      }

    refund.map(r => Event.BetReturned(r.seat, r.amount)).toVector ++ revealed ++ streets ++
      showdown ++ awards :+ Event.HandEnded

  /** R18: 리버의 마지막 공격자부터, 없으면 버튼의 왼쪽부터. 공개된 패를 이기거나 비기면 공개하고 지면 버린다. */
  private def showInOrder(
      hand: HandState,
      contenders: Vector[Int],
      value: Int => HandValue
  ): Vector[Event] =
    val order = hand.lastAggressor.fold(contenders) { first =>
      first +: Seats.clockwiseFrom(first, contenders).filterNot(_ == first)
    }
    val (events, _) =
      order.foldLeft((Vector.empty[Event], Option.empty[HandValue])) {
        case ((events, best), seat) =>
          val mine = value(seat)
          if best.forall(mine >= _) then
            (events :+ Event.CardsShown(seat, hand.secrets.holeCards(seat)), Some(mine))
          else (events :+ Event.CardsMucked(seat), best)
      }
    events
