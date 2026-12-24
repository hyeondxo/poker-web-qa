package poker.engine

/** 상태에서 읽어 내는 베팅의 규칙 */
object Betting:

  /** 콜하려면 더 내야 하는 금액. 칩이 모자라면 남은 칩 전부다. */
  def toCall(state: GameState, seat: Int): Int =
    state.hand.fold(0) { hand =>
      val opponents = hand.contenders.filterNot(_ == seat)
      // R03: 상대가 모두 올인이면 그중 가장 큰 금액까지만 낸다.
      val required =
        if opponents.nonEmpty && opponents.forall(state.stacks(_) == 0) then
          hand.currentBet.min(opponents.map(hand.streetBet).max)
        else hand.currentBet
      (required - hand.streetBet(seat)).min(state.stacks(seat)).max(0)
    }

  /** 차례인 자리(R05). 없으면 이번 라운드의 베팅이 끝난 것이다. */
  def toAct(state: GameState): Option[Int] =
    state.hand.filter(hand => !hand.over && hand.contenders.size >= 2).flatMap { hand =>
      val canAct = hand.contenders.filter(state.stacks(_) > 0)
      Seats
        .clockwiseFrom(hand.lastActor, canAct)
        // R10: 칩이 남은 사람이 한 명이면 더 낼 금액이 있을 때만 묻는다.
        .find(seat => toCall(state, seat) > 0 || (!hand.acted(seat) && canAct.size >= 2))
    }
