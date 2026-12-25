package poker.server

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.*

import org.apache.pekko.Done

/** 저장소가 멈췄을 때의 핸드 기록 쓰기(Issue 47) */
class HandLogSuite extends munit.FunSuite:
  private given ExecutionContext = ExecutionContext.parasitic

  private def record(hand: Int): HandRecord =
    HandRecord(
      HandSummary(
        hand,
        1,
        1,
        Some(5),
        10,
        Vector.empty,
        Map.empty,
        Map.empty,
        Vector.empty,
        Map.empty,
        Map.empty
      ),
      Vector(HandAction(1, 1, false, "preflop", "fold", 0, 0))
    )

  /** `down`인 동안 쓰기가 실패하는 저장소 */
  private final class Flaky extends HandLog:
    val memory = MemoryHandLog()
    var down = true
    var attempts = 0

    def write(code: String, record: HandRecord): Future[Done] =
      attempts += 1
      if down then Future.failed(RuntimeException("저장소가 답하지 않음"))
      else memory.write(code, record)

    def hands(code: String): Future[Vector[ujson.Value]] = memory.hands(code)
    def actions(code: String, hand: Int): Future[Vector[ujson.Value]] = memory.actions(code, hand)

    def written: Vector[Int] = memory.hands("AAAAAA").value.get.get.map(_("hand").num.toInt)

  private def retrying(
      store: HandLog,
      timers: Timers,
      capacity: Int = 10000,
      fill: (String, Int) => Future[Done] = (_, _) => Future.successful(Done)
  ): RetryingHandLog =
    RetryingHandLog(store, fill, timers.schedule, capacity)

  /** 예약한 일을 시험이 직접 돌린다 */
  private final class Timers:
    val queued = mutable.Queue.empty[(FiniteDuration, () => Unit)]
    def schedule(delay: FiniteDuration, run: () => Unit): Unit = queued.enqueue(delay -> run)
    def fire(): Unit = queued.dequeueAll(_ => true).foreach(_._2())

  test("저장소가 돌아오면 못 쓴 핸드를 모두 다시 쓴다"):
    val store = Flaky()
    val timers = Timers()
    val log = retrying(store, timers)
    (1 to 50).foreach(n => log.write("AAAAAA", record(n)))
    timers.fire()
    assertEquals(store.written, Vector.empty[Int])
    store.down = false
    timers.fire()
    assertEquals(store.written, (1 to 50).toVector)
    assertEquals(timers.queued.size, 0)

  test("저장소가 죽어 있는 동안에는 간격을 두고 하나씩만 다시 쓴다"):
    val store = Flaky()
    val timers = Timers()
    val log = retrying(store, timers)
    (1 to 100).foreach(n => log.write("AAAAAA", record(n)))
    // 첫 실패 뒤에는 새 핸드가 와도 바로 보내지 않는다.
    assertEquals(store.attempts, 1)
    (1 to 10).foreach { round =>
      assertEquals(timers.queued.size, 1)
      assert(timers.queued.head._1 <= 2.seconds)
      timers.fire()
      assertEquals(store.attempts, 1 + round)
    }

  test("상한을 넘어 메모리에서 버린 핸드는 나중에 이벤트에서 다시 만들어 채운다"):
    val store = Flaky()
    val timers = Timers()
    var asked = Vector.empty[(String, Int)]
    val log = retrying(
      store,
      timers,
      capacity = 3,
      fill = (code, finished) =>
        asked :+= code -> finished
        (1 to finished)
          .filterNot(store.written.toSet)
          .foldLeft(Future.successful[Done](Done))((done, n) =>
            done.flatMap(_ => store.write(code, record(n)))
          )
    )
    (1 to 10).foreach(n => log.write("AAAAAA", record(n)))
    store.down = false
    timers.fire()
    assertEquals(store.written, (1 to 10).toVector)
    assertEquals(asked, Vector("AAAAAA" -> 10))
    assertEquals(timers.queued.size, 0)

  test("저장소가 죽어 있는 동안에는 채우기도 간격을 두고 하나씩만 해 보고 돌아오면 끝낸다"):
    val store = Flaky()
    val timers = Timers()
    var runs = Vector.empty[String]
    val log = retrying(
      store,
      timers,
      fill = (code, _) =>
        runs :+= code
        store.write(code, record(1))
    )
    log.catchUp("AAAAAA", 1)
    log.catchUp("BBBBBB", 1)
    log.catchUp("BBBBBB", 1)
    assertEquals(runs.size, 1)
    (1 to 5).foreach { round =>
      assertEquals(timers.queued.size, 1)
      timers.fire()
      assertEquals(runs.size, 1 + round)
    }
    runs = Vector.empty
    store.down = false
    timers.fire()
    assertEquals(runs.sorted, Vector("AAAAAA", "BBBBBB"))
    assertEquals(timers.queued.size, 0)

  test("행동을 다 쓰지 못하면 요약을 쓰지 않는다"):
    var written = Vector.empty[String]
    def write(name: String, fail: Boolean = false) = () =>
      if fail then Future.failed(RuntimeException("저장소가 답하지 않음"))
      else
        written :+= name
        Future.successful(Done)
    val failed = HandLog.inOrder(Vector(write("1"), write("2", fail = true)), write("요약"))
    assert(failed.value.get.isFailure)
    assertEquals(written, Vector("1"))
    written = Vector.empty
    HandLog.inOrder(Vector(write("1"), write("2")), write("요약"))
    assertEquals(written, Vector("1", "2", "요약"))
