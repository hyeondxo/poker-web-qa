package poker.engine

/** 레벨과 남은 시간(R04). 시간은 [[Command.Advance]]로만 흐른다.
  *
  * @param level
  *   지금 레벨(1부터). 마지막 레벨에서는 더 오르지 않고 남은 시간만 다시 돈다.
  */
final case class LevelClock(level: Int, durationMillis: Long, remainingMillis: Long):

  /** `millis`(0 이상)만큼 흐른 뒤. 남은 시간이 다 되는 순간 다음 레벨이다. */
  def advance(millis: Long): LevelClock =
    if millis < remainingMillis then copy(remainingMillis = remainingMillis - millis)
    else
      val beyond = millis - remainingMillis
      val passed = 1 + beyond / durationMillis
      copy(
        level = (level + passed).min(Blinds.levels.size.toLong).toInt,
        remainingMillis = durationMillis - beyond % durationMillis
      )

object Tournament:

  /** 핸드가 끝난 뒤의 상태에서 이번에 탈락한 자리의 순위를 정한다(R21, R22). 한 명만 남으면 그 사람의 1위도 함께 정한다. */
  private[engine] def rank(state: GameState): Option[Event] =
    state.hand.filter(_.over).flatMap { hand =>
      val out = hand.players.filter(state.stacks(_) == 0)
      Option.when(out.nonEmpty) {
        val survivors = state.stacks.filter(_._2 > 0).keys.toVector
        // R22: 핸드를 시작할 때 칩이 더 많던 사람이 위이고, 같으면 공동 순위다.
        val places = out.map { seat =>
          val above = out.count(hand.startingStacks(_) > hand.startingStacks(seat))
          seat -> (survivors.size + 1 + above)
        }.toMap
        val winner = if survivors.size == 1 then Map(survivors.head -> 1) else Map.empty
        Event.PlayersRanked(places ++ winner)
      }
    }
