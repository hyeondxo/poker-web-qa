package poker.engine

/** 베팅 라운드 */
enum Street:
  case Preflop, Flop, Turn, River

/** 남에게 보이면 안 되는 것. 자리마다 볼 수 있는 정보를 뽑을 때 여기만 가리면 된다.
  *
  * @param holeCards
  *   자리마다의 손패(받은 순서)
  * @param deck
  *   아직 나오지 않은 카드
  */
final case class Secrets private[engine] (holeCards: Map[Int, Vector[Card]], deck: Vector[Card])

/** 핸드 하나의 상태
  *
  * @param players
  *   카드를 받은 자리. 나누는 순서(ON12)다.
  * @param startingStacks
  *   블라인드를 내기 전의 칩
  * @param streetBets
  *   이번 라운드에 낸 금액
  * @param committed
  *   이 핸드에서 낸 금액
  * @param acted
  *   이번 라운드에 행동한 자리. 블라인드를 낸 것은 행동이 아니다.
  * @param currentBet
  *   이번 라운드에 맞춰야 하는 금액. 모자란 빅 블라인드도 다 낸 것으로 본다(R03).
  * @param fullRaiseSize
  *   이번 라운드에서 가장 큰 완전한 베팅이나 레이즈의 폭(R07)
  * @param lastActor
  *   이 자리의 왼쪽부터 차례를 찾는다.
  * @param lastAggressor
  *   이번 라운드에서 마지막으로 베팅하거나 레이즈한 자리
  * @param shown
  *   패를 공개한 자리(공개한 순서)
  * @param mucked
  *   쇼다운까지 갔지만 패를 버린 자리
  * @param awarded
  *   팟에서 이미 나눠 준 금액
  * @param over
  *   핸드가 끝났는지
  */
final case class HandState private[engine] (
    number: Int,
    level: Int,
    blinds: Blinds,
    positions: Positions,
    players: Vector[Int],
    startingStacks: Map[Int, Int],
    street: Street,
    board: Vector[Card],
    streetBets: Map[Int, Int],
    committed: Map[Int, Int],
    folded: Set[Int],
    acted: Set[Int],
    currentBet: Int,
    fullRaiseSize: Int,
    lastActor: Int,
    lastAggressor: Option[Int],
    shown: Vector[Int],
    mucked: Vector[Int],
    awarded: Int,
    over: Boolean,
    secrets: Secrets
):
  /** 폴드하지 않은 자리 */
  def contenders: Vector[Int] = players.filterNot(folded)

  def streetBet(seat: Int): Int = streetBets.getOrElse(seat, 0)

/** 토너먼트의 상태. [[Engine.apply]]로만 바뀌므로 이벤트만으로 되살릴 수 있다.
  *
  * @param stacks
  *   자리마다 아직 내지 않은 칩
  * @param hand
  *   진행 중이거나 마지막으로 끝난 핸드
  * @param clock
  *   레벨과 남은 시간. 앉기 전에는 없다.
  * @param ranks
  *   순위가 정해진 자리(R21, R22)
  */
final case class GameState private[engine] (
    stacks: Map[Int, Int],
    hand: Option[HandState],
    clock: Option[LevelClock],
    ranks: Map[Int, Int]
):
  /** 한 명이 칩을 모두 가졌는지(R21) */
  def finished: Boolean = ranks.values.exists(_ == 1)

  /** 언제나 처음 앉을 때의 합과 같다. */
  def totalChips: Int =
    stacks.values.sum + hand.filterNot(_.over).fold(0)(h => h.committed.values.sum - h.awarded)

object GameState:
  val empty: GameState = GameState(Map.empty, None, None, Map.empty)
