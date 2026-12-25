package poker.server

/** 시나리오로 만든 방의 시계. 재생하는 동안에는 `advance`로만 움직이고, 재생이 끝난 뒤 첫 화면이 열리면 그때부터 실제 시간이 흐른다. 메모리에만 있어 서버를 다시
  * 켜면 보통의 방이 된다.
  *
  * @param absent
  *   시작할 때 접속하지 않은 자리(`connected: false`)
  */
final class Stage(val absent: Set[Int], real: () => Long = Env.systemClock):
  private var manual = real()
  private var waiting = false
  private var openedAt: Option[Long] = None

  def now(): Long = synchronized(openedAt.fold(manual)(at => manual + (real() - at)))

  def held: Boolean = synchronized(openedAt.isEmpty)

  def advance(millis: Long): Unit = synchronized { manual += millis }

  /** 재생이 끝남. 화면을 기다린다. */
  def finish(): Unit = synchronized { waiting = true }

  /** 화면이 열림. 시간이 흐르기 시작했으면 참이다. */
  def open(): Boolean = synchronized {
    val opens = waiting && openedAt.isEmpty
    if opens then openedAt = Some(real())
    opens
  }
