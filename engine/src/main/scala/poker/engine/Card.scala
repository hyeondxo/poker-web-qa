package poker.engine

/** 카드의 숫자. `value`는 2~14이고 A가 14이다. */
enum Rank(val value: Int, val symbol: Char):
  case Two extends Rank(2, '2')
  case Three extends Rank(3, '3')
  case Four extends Rank(4, '4')
  case Five extends Rank(5, '5')
  case Six extends Rank(6, '6')
  case Seven extends Rank(7, '7')
  case Eight extends Rank(8, '8')
  case Nine extends Rank(9, '9')
  case Ten extends Rank(10, 'T')
  case Jack extends Rank(11, 'J')
  case Queen extends Rank(12, 'Q')
  case King extends Rank(13, 'K')
  case Ace extends Rank(14, 'A')

/** 무늬. 높고 낮음이 없다. 선언 순서는 덱의 기본 순서에만 쓴다. */
enum Suit(val symbol: Char):
  case Clubs extends Suit('c')
  case Diamonds extends Suit('d')
  case Hearts extends Suit('h')
  case Spades extends Suit('s')

final case class Card(rank: Rank, suit: Suit):
  override def toString: String = s"${rank.symbol}${suit.symbol}"

object Card:
  /** "As", "Td"처럼 두 글자로 적은 카드를 읽는다. */
  def parse(text: String): Option[Card] =
    if text.length != 2 then None
    else
      for
        rank <- Rank.values.find(_.symbol == text(0))
        suit <- Suit.values.find(_.symbol == text(1))
      yield Card(rank, suit)

object Deck:
  /** 섞지 않은 52장. 순서는 2c 2d 2h 2s 3c ... As. */
  val standard: Vector[Card] =
    for
      rank <- Rank.values.toVector
      suit <- Suit.values.toVector
    yield Card(rank, suit)

  /** Fisher-Yates 셔플. 엔진은 난수를 만들지 않는다.
    *
    * @param nextInt
    *   `bound`를 받아 0 이상 `bound` 미만의 균등한 정수를 돌려주는 함수. 서버는 `SecureRandom.nextInt`를 넣는다.
    */
  def shuffle(cards: Vector[Card], nextInt: Int => Int): Vector[Card] =
    (cards.size - 1 to 1 by -1).foldLeft(cards) { (deck, i) =>
      val j = nextInt(i + 1)
      deck.updated(i, deck(j)).updated(j, deck(i))
    }
