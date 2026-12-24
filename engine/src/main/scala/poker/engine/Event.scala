package poker.engine

enum BlindKind:
  case Small, Big

/** 일어난 일. 차례대로 [[Engine.apply]]에 넣으면 상태가 되살아난다.
  *
  * `HandStarted.deck`과 `HoleCardsDealt.cards`는 그대로 밖에 보내면 안 된다. `AllInRevealed`와 `CardsShown`에 담긴
  * 카드는 모두에게 보여 주는 것이다.
  */
enum Event:
  case PlayersSeated(stacks: Map[Int, Int], clock: LevelClock)

  /** @param clock 흐른 뒤의 레벨과 남은 시간 */
  case TimeAdvanced(clock: LevelClock)

  /** 이번 핸드로 순위가 정해진 자리(R21, R22) */
  case PlayersRanked(ranks: Map[Int, Int])
  case HandStarted(number: Int, level: Int, positions: Positions, deck: Vector[Card])
  case BlindPosted(seat: Int, kind: BlindKind, amount: Int)
  case HoleCardsDealt(seat: Int, cards: Vector[Card])

  /** @param paid 이 행동으로 새로 낸 칩 */
  case PlayerActed(seat: Int, action: Action, paid: Int)
  case StreetDealt(street: Street, cards: Vector[Card])

  /** 콜되지 않은 금액을 돌려줌(R12) */
  case BetReturned(seat: Int, amount: Int)

  /** 올인이 있는 쇼다운에서 남은 패를 한꺼번에 공개함(R17). 버튼의 왼쪽부터다. */
  case AllInRevealed(hands: Vector[(Int, Vector[Card])])

  /** 올인이 없는 쇼다운에서 차례로 공개함(R18) */
  case CardsShown(seat: Int, cards: Vector[Card])

  /** 올인이 없는 쇼다운에서 진 패를 공개하지 않고 버림(R18) */
  case CardsMucked(seat: Int)

  /** 팟 하나를 나눔. 마지막 사이드팟부터 나온다(R14).
    *
    * @param pot
    *   0이 메인팟
    */
  case PotAwarded(pot: Int, amount: Int, eligible: Vector[Int], winners: Vector[Payout])

  case HandEnded
