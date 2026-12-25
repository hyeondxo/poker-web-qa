package poker.server

import scala.concurrent.Future

/** 준비 작업처럼 한 번 성공하면 되는 일. 성공한 결과와 진행 중인 일은 함께 쓰고, 실패는 기억하지 않아 다음 호출에서 다시 한다. */
final class UntilSuccess[A](run: () => Future[A]):
  private var last: Option[Future[A]] = None

  def apply(): Future[A] = synchronized {
    last.filterNot(_.value.exists(_.isFailure)).getOrElse {
      val next = run()
      last = Some(next)
      next
    }
  }
