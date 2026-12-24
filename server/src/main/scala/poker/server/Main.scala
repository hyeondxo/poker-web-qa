package poker.server

import scala.concurrent.Await
import scala.concurrent.duration.*
import scala.util.{Failure, Success, Try}

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.actor.typed.scaladsl.AskPattern.*
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.util.Timeout

/** 서버를 켠다. 저장에는 Cassandra가 필요하다(`docker compose up -d`). 포트는 `POKER_PORT`(기본 8080), 핸드 사이의 시간은
  * `POKER_HAND_PAUSE_MS`(기본 4000), 봇의 지연은 `POKER_BOT_DELAY_MS`(기본 1000-2000)로 바꾼다. 켜지 못하면 종료 코드 1로
  * 끝난다.
  */
@main def runServer(): Unit =
  val port = sys.env.get("POKER_PORT").fold(8080)(_.toInt)
  val pause = sys.env.get("POKER_HAND_PAUSE_MS").fold(4000L)(_.toLong)
  // "0"이면 바로, "1000-2000"이면 그 사이에서 고른다.
  val botDelay = sys.env.get("POKER_BOT_DELAY_MS").fold((1000L, 2000L)) { text =>
    val parts = text.split('-').map(_.toLong)
    (parts.head, parts.last)
  }
  val dice = Dice()

  val guardian: Behavior[Rooms.Deliver] = Behaviors.setup: context =>
    val env = Env(dice, CassandraHandLog(context.system), pause, botDelay)
    val rooms = context.spawn(Rooms(code => TournamentActor(code, env)), "rooms")
    val service = RoomService(rooms, dice, env.handLog)(using context.system)
    val warmup = context.spawn(Warmup(), "warmup")
    Try(
      awaitStore(warmup, attempts = 6)(using context.system)
    ).flatMap(_ =>
      Try(
        Await.result(HttpServer.start("127.0.0.1", port, service)(using context.system), 10.seconds)
      )
    ) match
      case Success(binding) =>
        context.log.info("서버 시작: {}", binding.localAddress)
      case Failure(error) =>
        context.log.error("서버를 켜지 못했습니다", error)
        sys.exit(1)
    Behaviors.receiveMessage: message =>
      rooms ! message
      Behaviors.same

  ActorSystem(guardian, "poker-server"): Unit

/** 저장소에 쓸 수 있을 때까지 기다린다. */
private def awaitStore(warmup: ActorRef[ActorRef[Done]], attempts: Int)(using
    system: ActorSystem[?]
): Unit =
  given Timeout = Timeout(20.seconds)
  Try(Await.result(warmup.ask[Done](identity), 21.seconds)) match
    case Failure(_) if attempts > 1 => awaitStore(warmup, attempts - 1)
    case Failure(error)             => throw error
    case Success(_)                 => ()
