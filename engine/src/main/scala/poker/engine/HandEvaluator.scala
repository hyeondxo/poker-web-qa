package poker.engine

/** 족보 이름. 선언 순서가 낮은 족보부터이고 `ordinal`이 클수록 높다(R16). */
enum HandCategory:
  case HighCard, OnePair, TwoPair, ThreeOfAKind, Straight, Flush, FullHouse, FourOfAKind,
    StraightFlush

/** 비교할 수 있는 패의 값.
  *
  * @param ranks
  *   같은 족보끼리 앞에서부터 비교하는 숫자(2~14). A-2-3-4-5 스트레이트의 높은 숫자는 5이다.
  */
final case class HandValue(category: HandCategory, ranks: List[Int]) extends Ordered[HandValue]:
  def compare(that: HandValue): Int =
    val byCategory = category.ordinal.compare(that.category.ordinal)
    if byCategory != 0 then byCategory
    else
      ranks
        .zip(that.ranks)
        .collectFirst { case (a, b) if a != b => a.compare(b) }
        .getOrElse(0)

/** @param value
  *   패의 값
  * @param bestFive
  *   그 값을 만드는 5장
  */
final case class EvaluatedHand(value: HandValue, bestFive: Vector[Card])

object HandEvaluator:
  import HandCategory.*

  /** 5~7장에서 가장 높은 5장을 고른다(R16). 무늬에는 높고 낮음이 없다.
    *
    * 서로 다른 카드 5~7장이 아니면 `IllegalArgumentException`을 던진다(호출하는 쪽의 오류).
    */
  def evaluate(cards: Seq[Card]): EvaluatedHand =
    require(cards.size >= 5 && cards.size <= 7, "카드는 5~7장이어야 합니다")
    require(cards.distinct.size == cards.size, "같은 카드가 두 번 있습니다")

    val all = cards.toVector.sortBy(card => -card.rank.value)
    // 같은 숫자끼리 묶어 (장수, 숫자)가 큰 순서로 놓는다.
    val groups = all.groupBy(_.rank.value).toVector.sortBy((rank, same) => (-same.size, -rank))
    val flush = all.groupBy(_.suit).values.find(_.size >= 5)

    def grouped(category: HandCategory, main: Vector[(Int, Vector[Card])], kickers: Int) =
      val used = main.flatMap(_._2)
      val rest = all.filterNot(used.contains).take(kickers)
      val ranks = main.map(_._1) ++ rest.map(_.rank.value)
      EvaluatedHand(HandValue(category, ranks.toList), used ++ rest)

    def straightOf(category: HandCategory, from: Vector[Card]): Option[EvaluatedHand] =
      val byRank = from.map(card => card.rank.value -> card).toMap
      // A는 A-2-3-4-5에서만 1로 쓴다. Q-K-A-2-3은 이어지지 않는다.
      (14 to 5 by -1)
        .find(high => (high - 4 to high).forall(r => byRank.contains(if r == 1 then 14 else r)))
        .map { high =>
          val five = (high to high - 4 by -1).map(r => byRank(if r == 1 then 14 else r)).toVector
          EvaluatedHand(HandValue(category, List(high)), five)
        }

    def flushHand(suited: Vector[Card]) =
      val five = suited.take(5)
      EvaluatedHand(HandValue(Flush, five.map(_.rank.value).toList), five)

    def fullHouse: Option[EvaluatedHand] =
      val (trips, triple) = groups.head
      if triple.size != 3 then None
      else
        // 두 번째 묶음: 페어나 또 다른 트리플 가운데 숫자가 가장 큰 것
        groups.tail.filter(_._2.size >= 2).maxByOption(_._1).map { (pair, two) =>
          EvaluatedHand(HandValue(FullHouse, List(trips, pair)), triple ++ two.take(2))
        }

    flush
      .flatMap(straightOf(StraightFlush, _))
      .orElse(Option.when(groups.head._2.size == 4)(grouped(FourOfAKind, groups.take(1), 1)))
      .orElse(fullHouse)
      .orElse(flush.map(flushHand))
      .orElse(straightOf(Straight, all))
      .getOrElse {
        groups.map(_._2.size) match
          case 3 +: _      => grouped(ThreeOfAKind, groups.take(1), 2)
          case 2 +: 2 +: _ => grouped(TwoPair, groups.take(2), 1)
          case 2 +: _      => grouped(OnePair, groups.take(1), 3)
          case _           => grouped(HighCard, Vector.empty, 5)
      }
