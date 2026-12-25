package poker.server

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.concurrent.Await
import scala.concurrent.duration.*
import scala.util.{Failure, Success, Try}

import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.persistence.cassandra.query.scaladsl.CassandraReadJournal
import org.apache.pekko.persistence.query.PersistenceQuery
import org.apache.pekko.stream.scaladsl.Sink

private val Usage = "사용법: exportScenario <방 코드> [마지막 핸드 번호] [출력 파일]"

/** 저장된 핸드를 시나리오 파일로 뽑는다. Cassandra만 있으면 되고 서버가 꺼져 있어도 된다.
  *
  * `sbt "server/runMain poker.server.exportScenario ABC234 3 hand.json"`. 출력 파일이 없으면 화면(표준 출력)에 쓴다.
  */
@main def exportScenario(args: String*): Unit =
  // 표준 출력에는 시나리오만 쓰고 로그는 표준 오류로 보낸다.
  System.setProperty("poker.log.target", "System.err")
  val (code, rest) = args.toList match
    case code :: rest if rest.size <= 2 => (code.toUpperCase(java.util.Locale.ROOT), rest)
    case _                              => fail(Usage)
  val (hand, output) = rest match
    case number :: tail if number.toIntOption.isDefined && tail.size <= 1 =>
      (number.toIntOption, tail.headOption)
    case Nil        => (None, None)
    case List(file) => (None, Some(file))
    case _          => fail(Usage)

  val system = ActorSystem("poker-export")
  val result = Try {
    given ActorSystem = system
    val journal = PersistenceQuery(system)
      .readJournalFor[CassandraReadJournal](CassandraReadJournal.Identifier)
    val stored = journal
      .currentEventsByPersistenceId(s"tournament|$code", 0L, Long.MaxValue)
      .map(_.event.asInstanceOf[RoomEvent])
      .runWith(Sink.seq)
    ScenarioExport.of(code, Await.result(stored, 30.seconds), hand)
  }
  Await.result(system.terminate(), 10.seconds): Unit
  result match
    case Failure(error)           => fail(s"기록을 읽지 못했습니다: ${error.getMessage}")
    case Success(Left(message))   => fail(message)
    case Success(Right(scenario)) =>
      val text = ujson.write(scenario, indent = 2) + "\n"
      output match
        case Some(file) => Files.writeString(Path.of(file), text, UTF_8): Unit
        case None       => print(text)

private def fail(message: String): Nothing =
  System.err.println(message)
  sys.exit(1)
