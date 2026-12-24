package poker.engine

enum BlindKind:
  case Small, Big

/** 일어난 일. 차례대로 [[Engine.apply]]에 넣으면 상태가 되살아난다.
  *
  * `HandStarted.deck`과 `HoleCardsDealt.cards`는 그대로 밖에 보내면 안 된다.
  */
enum Event:
  case PlayersSeated(stacks: Map[Int, Int])
  case HandStarted(number: Int, level: Int, positions: Positions, deck: Vector[Card])
  case BlindPosted(seat: Int, kind: BlindKind, amount: Int)
  case HoleCardsDealt(seat: Int, cards: Vector[Card])

  /** @param paid 이 행동으로 새로 낸 칩 */
  case PlayerActed(seat: Int, action: Action, paid: Int)
  case StreetDealt(street: Street, cards: Vector[Card])
