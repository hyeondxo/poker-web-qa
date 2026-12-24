package poker.server

import scala.concurrent.Await
import scala.concurrent.duration.*
import scala.util.{Failure, Success, Try}

import org.apache.pekko.actor.typed.ActorSystem

/** 서버를 켠다. 포트는 환경 변수 `POKER_PORT`로 바꾸고, 없으면 8080이다. 켜지 못하면 종료 코드 1로 끝난다. */
@main def runServer(): Unit =
  val port = sys.env.get("POKER_PORT").fold(8080)(_.toInt)
  val dice = Dice()
  given system: ActorSystem[Rooms.Deliver] =
    ActorSystem(Rooms(code => TournamentActor(code, dice)), "poker-server")

  val rooms = RoomService(system, dice)
  Try(Await.result(HttpServer.start("127.0.0.1", port, rooms), 10.seconds)) match
    case Success(binding) =>
      system.log.info("서버 시작: {}", binding.localAddress)
    case Failure(error) =>
      system.log.error("서버를 켜지 못했습니다", error)
      sys.exit(1)
