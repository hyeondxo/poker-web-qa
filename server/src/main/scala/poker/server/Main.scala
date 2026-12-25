package poker.server

import java.io.File
import scala.concurrent.Await
import scala.concurrent.duration.*
import scala.util.{Failure, Success, Try}

import com.typesafe.config.{Config, ConfigFactory, ConfigParseOptions}
import org.apache.pekko.Done
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.actor.typed.scaladsl.AskPattern.*
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.persistence.cassandra.query.scaladsl.CassandraReadJournal
import org.apache.pekko.persistence.query.PersistenceQuery
import org.apache.pekko.stream.Materializer
import org.apache.pekko.util.Timeout

/** 서버를 켠다. 저장에는 Cassandra가 필요하다(개발에는 `docker compose -f compose.dev.yaml up -d --wait`). 포트는
  * `POKER_PORT`(기본 8080), 핸드 사이의 시간은 `POKER_HAND_PAUSE_MS`(기본 4000), 봇의 지연은 `POKER_BOT_DELAY_MS`(기본
  * 1000-2000)로 바꾼다. 테스트 모드는 `POKER_TEST_CONFIG=server/test-mode.conf`로 켠다. 켜지 못하면 종료 코드 1로 끝난다. 듣는
  * 주소(`POKER_HOST`, 기본 127.0.0.1), 화면의 폴더(`POKER_WEB_DIR`), 초대 링크의 주소(`POKER_PUBLIC_HOST`,
  * `POKER_PUBLIC_PORT`)는 Docker 실행이 쓴다.
  */
@main def runServer(): Unit =
  val port = sys.env.get("POKER_PORT").fold(8080)(_.toInt)
  val pause = sys.env.get("POKER_HAND_PAUSE_MS").fold(4000L)(_.toLong)
  // "0"이면 바로, "1000-2000"이면 그 사이에서 고른다.
  val botDelay = sys.env.get("POKER_BOT_DELAY_MS").fold((1000L, 2000L)) { text =>
    val parts = text.split('-').map(_.toLong)
    (parts.head, parts.last)
  }
  val host = setting("POKER_HOST").getOrElse("127.0.0.1")
  val publicPort = setting("POKER_PUBLIC_PORT").fold(port)(_.toInt)
  val site = HttpServer.Site(
    webDir = setting("POKER_WEB_DIR").map(File(_)),
    publicUrl = setting("POKER_PUBLIC_HOST").map(name => s"http://$name:$publicPort")
  )
  val dice = Dice()
  val config = loadConfig(setting("POKER_TEST_CONFIG"))
  val testMode = config.getBoolean("poker.test-mode")

  val guardian: Behavior[Rooms.Command] = Behaviors.setup: context =>
    val tables = CassandraHandLog(context.system)
    val journal = PersistenceQuery(context.system)
      .readJournalFor[CassandraReadJournal](CassandraReadJournal.Identifier)
    given Materializer = Materializer(context.system)
    val handLog = RetryingHandLog(
      tables,
      Backfill(
        tables,
        code =>
          journal
            .currentEventsByPersistenceId(s"tournament|$code", 0L, Long.MaxValue)
            .map(_.event)
      )(using summon[Materializer], context.system.executionContext),
      (after, run) =>
        context.system.scheduler.scheduleOnce(after, () => run())(using
          context.system.executionContext
        ): Unit
    )(using context.system.executionContext)
    val env = Env(dice, handLog, pause, botDelay)
    val bench = Option.when(testMode)(TestBench(dice)(using context.system))
    val rooms = context.spawn(
      Rooms((code, idle) => TournamentActor(code, bench.fold(env)(_.env(code, env)), idle)),
      "rooms"
    )
    val service = RoomService(rooms, dice, env.handLog)(using context.system)
    val warmup = context.spawn(Warmup(), "warmup")
    Try(
      awaitStore(warmup, attempts = 6)(using context.system)
    ).flatMap(_ =>
      Try(
        Await.result(
          HttpServer.start(host, port, service, bench, site)(using context.system),
          10.seconds
        )
      )
    ) match
      case Success(binding) =>
        context.log.info("서버 시작: {}", binding.localAddress)
        if testMode then context.log.warn("테스트 모드입니다. /api/test 아래의 주소가 열려 있습니다")
      case Failure(error) =>
        context.log.error("서버를 켜지 못했습니다", error)
        sys.exit(1)
    Behaviors.receiveMessage: message =>
      rooms ! message
      Behaviors.same

  ActorSystem(guardian, "poker-server", config): Unit

/** 빈 값은 없는 것으로 본다. Docker는 정하지 않은 값을 빈 글로 넘긴다. */
private def setting(name: String): Option[String] =
  sys.env.get(name).map(_.trim).filter(_.nonEmpty)

/** 기본 설정. 테스트 설정 파일을 주면 그 값이 먼저다. 파일이 없으면 켜지 않는다. */
private def loadConfig(testConfig: Option[String]): Config =
  testConfig.fold(ConfigFactory.load()) { file =>
    ConfigFactory
      .parseFile(File(file), ConfigParseOptions.defaults().setAllowMissing(false))
      .withFallback(ConfigFactory.load())
      .resolve()
  }

/** 저장소에 쓸 수 있을 때까지 기다린다. */
private def awaitStore(warmup: ActorRef[ActorRef[Done]], attempts: Int)(using
    system: ActorSystem[?]
): Unit =
  given Timeout = Timeout(20.seconds)
  Try(Await.result(warmup.ask[Done](identity), 21.seconds)) match
    case Failure(_) if attempts > 1 => awaitStore(warmup, attempts - 1)
    case Failure(error)             => throw error
    case Success(_)                 => ()
