package poker.server

import scala.collection.mutable
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*

import org.apache.pekko.actor.testkit.typed.scaladsl.ActorTestKit
import org.apache.pekko.persistence.query.PersistenceQuery
import org.apache.pekko.persistence.testkit.query.scaladsl.PersistenceTestKitReadJournal
import org.apache.pekko.stream.Materializer

/** 서버가 꺼지면 메모리에 있던 못 쓴 핸드는 사라진다. 방이 다시 열리면 저장된 이벤트에서 채운다(Issue 58). */
class BackfillSuite extends munit.FunSuite:
  import TournamentActor.Msg

  private val kit = ActorTestKit("backfill-test", TestConfig.memory)
  private given ExecutionContext = kit.system.executionContext
  private given Materializer = Materializer(kit.system)
  private val journal = PersistenceQuery(kit.system)
    .readJournalFor[PersistenceTestKitReadJournal](PersistenceTestKitReadJournal.Identifier)

  override def afterAll(): Unit = kit.shutdownTestKit()

  private def read[A](future: Future[A]): A = Await.result(future, 5.seconds)

  /** `lost`는 꺼진 서버가 표에 쓰지 못한 핸드다. `keep`에 든 것만 표에 남아 있다. */
  private def reopened(code: String, table: TestTable, keep: Set[Int]): Unit =
    val store = MemoryHandLog()
    val records = mutable.Map.empty[Int, HandRecord]
    val events = (id: String) =>
      journal.currentEventsByPersistenceId(s"tournament|$id", 0L, Long.MaxValue).map(_.event)
    val log = RetryingHandLog(
      store,
      Backfill(store, events),
      (after, run) =>
        kit.system.scheduler.scheduleOnce(after, () => run())(using
          kit.system.executionContext
        ): Unit
    )
    kit.stop(table.room)
    val expected = read(table.handLog.hands(code))
    expected.map(_("hand").num.toInt).filter(keep).foreach { hand =>
      records(hand) = table.handLog.record(code, hand)
      read(store.write(code, records(hand)))
    }

    val again = kit.spawn(TournamentActor(code, table.env.copy(handLog = log)))
    val probe = kit.createTestProbe[Either[RoomError, Room]]()
    again ! Msg.Get(probe.ref)
    assert(probe.receiveMessage(5.seconds).isRight)

    probe.awaitAssert(
      {
        assertEquals(read(store.hands(code)), expected)
        expected.map(_("hand").num.toInt).foreach { hand =>
          assertEquals(read(store.actions(code, hand)), read(table.handLog.actions(code, hand)))
        }
      },
      5.seconds
    )

  private def play(code: String, hands: Int): TestTable =
    val table = TestTable(kit, code, 2)
    table.timeOut() // 서버가 대신한 행동의 이유도 다시 만들어야 한다.
    while table.state.handNumber <= hands do table.callOrCheck()
    table

  test("다시 열린 방은 마지막 핸드만이 아니라 빠진 핸드를 모두 채운다"):
    reopened("BACKAA", play("BACKAA", 4), keep = Set.empty)

  test("가운데만 빠져 있어도 채운다"):
    reopened("BACKBB", play("BACKBB", 4), keep = Set(1, 3))
