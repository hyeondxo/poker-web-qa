package poker.server

import scala.concurrent.Future

class UntilSuccessSuite extends munit.FunSuite:

  test("첫 시도가 실패해도 다음 호출에서 다시 하고, 성공한 뒤에는 다시 하지 않는다"):
    var runs = 0
    val ready = UntilSuccess { () =>
      runs += 1
      if runs == 1 then Future.failed(RuntimeException("저장소가 답하지 않음"))
      else Future.successful(runs)
    }
    assert(ready().value.get.isFailure)
    assertEquals(ready().value.get.get, 2)
    assertEquals(ready().value.get.get, 2)
    assertEquals(runs, 2)
