package poker.server

import com.typesafe.config.{Config, ConfigFactory}
import org.apache.pekko.persistence.testkit.{
  PersistenceTestKitPlugin,
  PersistenceTestKitSnapshotPlugin
}

/** Cassandra 없이 메모리에 저장하는 설정. 직렬화는 실제와 같이 거친다. */
object TestConfig:
  val memory: Config =
    PersistenceTestKitPlugin.config
      .withFallback(PersistenceTestKitSnapshotPlugin.config)
      .withFallback(ConfigFactory.load())
      .resolve()
