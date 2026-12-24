package poker.scenario

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

/** 재생 명령: `sbt "scenario/run <시나리오 파일> [기록 파일]"`. 기록 파일이 없으면 화면에 쓴다. */
object Main:

  def main(args: Array[String]): Unit =
    val result = args.toList match
      case input :: rest if rest.size <= 1 =>
        replay(Path.of(input)).map { record =>
          val json = ujson.write(record, indent = 2)
          rest.headOption match
            case Some(output) => Files.writeString(Path.of(output), json + "\n", UTF_8): Unit
            case None         => println(json)
        }
      case _ => Left("사용법: scenario/run <시나리오 파일> [기록 파일]")

    result.left.foreach { message =>
      System.err.println(message)
      sys.exit(1)
    }

  private def replay(path: Path): Either[String, ujson.Obj] =
    scala.util
      .Try(Files.readString(path, UTF_8))
      .toEither
      .left
      .map(error => s"파일을 읽을 수 없습니다: $error")
      .flatMap(Scenario.parse)
      .flatMap(Replay.run)
