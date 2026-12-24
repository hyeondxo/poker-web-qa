package poker.server

import poker.engine.Event

/** 끝난 핸드를 화면이 나눠 보여 주는 방법과, 그에 맞춰 다음 핸드까지 기다리는 시간. 두 곳이 시간을 따로 어림하지 않게 여기서만 정하고 화면은 `state`의
  * `hand.replay`를 따른다.
  */
object Replay:
  /** 나눠 보여 주는 한 단계의 시간 */
  val StepMillis = 700

  /** 공개가 끝난 뒤 승자와 금액을 보여 주는 가장 짧은 시간. 3초에 전달과 화면의 지연만큼을 더했다. */
  val MinResultMillis = 3500

  /** 밖에 보이는 사건 가운데 어디에서 끊어 보여 줄지. 위치 `i`는 앞의 `i`개까지 보여 주고 한 단계를 쉰다는 뜻이다. 마지막 행동 뒤에 남은 보드가 깔리거나 패를
    * 공개했으면 보드의 거리마다, 그리고 첫 분배 앞에서 끊는다.
    */
  def cuts(shown: Vector[Event]): Vector[Int] =
    val tail = shown.indices.drop(shown.lastIndexWhere(_.isInstanceOf[Event.PlayerActed]) + 1)
    val runOut = tail.exists(i =>
      shown(i) match
        case _: Event.StreetDealt | _: Event.AllInRevealed => true
        case _                                             => false
    )
    if !runOut then Vector.empty
    else
      val firstAward = tail.find(shown(_).isInstanceOf[Event.PotAwarded])
      tail.filter(i => shown(i).isInstanceOf[Event.StreetDealt] || firstAward.contains(i)).toVector

  /** 끝난 핸드 뒤에 기다릴 시간. 설정이 0이면 기다리지 않는다. */
  def pauseMillis(room: Room, handPauseMillis: Long): Long =
    if handPauseMillis <= 0 then 0
    else
      val steps = cuts(room.handEvents.filter(SeatView.isPublic)).size
      steps.toLong * StepMillis + handPauseMillis.max(MinResultMillis)
