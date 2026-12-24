package poker.engine

/** 콜되지 않아 돌려주는 금액(R12) */
final case class Refund(seat: Int, amount: Int)

/** 팟 하나
  *
  * @param eligible
  *   가져갈 수 있는 자리(번호순)
  */
final case class Pot(amount: Int, eligible: Vector[Int])

/** 핸드에서 낸 금액(`committed`)으로 팟을 만든다. 상태를 바꾸지 않는 계산만 한다. */
object Pots:

  /** 가장 많이 낸 사람의 금액 가운데, 폴드한 사람까지 포함해 두 번째 금액을 넘는 부분(R12). 맞춘 사람이 있으면 없다. */
  def uncalled(committed: Map[Int, Int]): Option[Refund] =
    committed.toVector.sortBy((_, amount) => -amount) match
      case (seat, top) +: rest =>
        val second = rest.headOption.fold(0)(_._2)
        Option.when(top > second)(Refund(seat, top - second))
      case _ => None

  /** 메인팟부터 차례로 놓은 팟(R13). 콜되지 않은 금액은 먼저 빼고 넘긴다.
    *
    * 층은 폴드하지 않은 사람이 낸 금액으로 나눈다. 폴드한 사람의 칩은 낸 만큼 아래층부터 채우고, 가장 높은 층을 넘는 것이 있으면 마지막 팟에 넣어 칩의 합을 지킨다.
    */
  def build(committed: Map[Int, Int], folded: Set[Int]): Vector[Pot] =
    val (dead, live) = committed.partition((seat, _) => folded(seat))
    val levels = live.values.filter(_ > 0).toVector.distinct.sorted
    val layers = levels.zip(0 +: levels).map { (top, bottom) =>
      val eligible = live.filter(_._2 >= top).keys.toVector.sorted
      val amount = eligible.size * (top - bottom) +
        dead.values.map(paid => paid.min(top) - paid.min(bottom)).sum
      Pot(amount, eligible)
    }
    val excess = dead.values.map(paid => (paid - levels.lastOption.getOrElse(0)).max(0)).sum
    layers.lastOption match
      case Some(last) => layers.init :+ last.copy(amount = last.amount + excess)
      case None       => layers
