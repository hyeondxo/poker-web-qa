package poker.server

import scala.concurrent.duration.*

import com.typesafe.config.{Config, ConfigFactory}
import org.apache.pekko.actor.testkit.typed.scaladsl.ActorTestKit
import org.apache.pekko.persistence.testkit.scaladsl.{PersistenceTestKit, SnapshotTestKit}
import org.apache.pekko.persistence.testkit.{
  JournalOperation,
  PersistenceTestKitPlugin,
  PersistenceTestKitSnapshotPlugin,
  ProcessingPolicy,
  ProcessingResult,
  SnapshotOperation,
  StorageFailure
}

/** 저장소가 한동안 답하지 않은 뒤 방이 곧 되살아나는지 본다. 시험용 저장소에 실제 설정(application.conf)의 차단기 값을 그대로 얹는다. */
class StoreRecoverySuite extends munit.FunSuite:
  import TournamentActor.Msg

  override val munitTimeout: Duration = 60.seconds

  /** 실제 저장 플러그인에 정한 차단기 값. 정하지 않았으면 Pekko의 기본값이다. */
  private def breaker(plugin: String, fallback: String): Config =
    val real = ConfigFactory.load()
    val defaults = real.getConfig(s"pekko.persistence.$fallback.circuit-breaker")
    val path = s"pekko.persistence.cassandra.$plugin.circuit-breaker"
    if real.hasPath(path) then real.getConfig(path).withFallback(defaults) else defaults

  private val config: Config =
    breaker("journal", "journal-plugin-fallback")
      .atPath(s"${PersistenceTestKitPlugin.PluginId}.circuit-breaker")
      .withFallback(
        breaker("snapshot", "snapshot-store-plugin-fallback")
          .atPath(s"${PersistenceTestKitSnapshotPlugin.PluginId}.circuit-breaker")
      )
      .withFallback(TestConfig.memory)

  private val kit = ActorTestKit("store-recovery-test", config)
  private val journal = PersistenceTestKit(kit.system)
  private val snapshots = SnapshotTestKit(kit.system)

  override def afterAll(): Unit = kit.shutdownTestKit()

  private val env = Env(Dice(), MemoryHandLog(), handPauseMillis = 0, botDelayMillis = (0, 0))

  private val Down = StorageFailure(RuntimeException("저장소가 답하지 않음"))

  /** 방 넷을 만들고 끈다. 저장소가 12초 동안 죽어 있는 채로 다시 켠 뒤, 저장소가 돌아온 때부터 10초 안에 모두 답하는지 본다. */
  private def recoversWithin10s(codes: Seq[String])(down: () => Unit)(up: () => Unit): Unit =
    codes.foreach { code =>
      val first = kit.spawn(TournamentActor(code, env))
      val made = kit.createTestProbe[Either[RoomError, Ticket]]()
      first ! Msg.Create(1, "가", false, made.ref)
      assert(made.receiveMessage(5.seconds).isRight)
      kit.stop(first)
    }

    down()
    val probes = codes.map { code =>
      val again = kit.spawn(TournamentActor(code, env))
      val probe = kit.createTestProbe[Either[RoomError, Room]]()
      again ! Msg.Get(probe.ref)
      probe
    }
    Thread.sleep(12000)
    up()
    val deadline = 10.seconds.fromNow
    probes.foreach(probe => assert(probe.receiveMessage(deadline.timeLeft).isRight))

  test("스냅샷 저장소가 죽었다가 돌아오면 10초 안에 방이 돌아온다"):
    recoversWithin10s(Seq("SNAPAA", "SNAPBB", "SNAPCC", "SNAPDD"))(() =>
      snapshots.withPolicy(new ProcessingPolicy[SnapshotOperation]:
        def tryProcess(id: String, operation: SnapshotOperation): ProcessingResult = Down)
    )(() => snapshots.resetPolicy())

  test("저널이 죽었다가 돌아오면 10초 안에 방이 돌아온다"):
    recoversWithin10s(Seq("JOURAA", "JOURBB", "JOURCC", "JOURDD"))(() =>
      journal.withPolicy(new ProcessingPolicy[JournalOperation]:
        def tryProcess(id: String, operation: JournalOperation): ProcessingResult = Down)
    )(() => journal.resetPolicy())
