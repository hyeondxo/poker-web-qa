package poker.server

import java.nio.file.Files
import scala.concurrent.Await
import scala.concurrent.duration.*

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.actor.typed.scaladsl.Behaviors

/** 화면까지 서버가 내는 실행(Docker, 기능 24) */
class SiteSuite extends munit.FunSuite:

  test("화면의 주소에는 index.html을 주고, /api의 없는 주소와 테스트 주소는 404"):
    val dir = Files.createTempDirectory("web")
    Files.writeString(dir.resolve("index.html"), "<title>화면</title>")
    Files.createDirectory(dir.resolve("assets"))
    Files.writeString(dir.resolve("assets/app.js"), "script")
    given system: ActorSystem[Rooms.Command] =
      ActorSystem(Behaviors.ignore, "site-test", TestConfig.memory)
    try
      val service = RoomService(system, Dice(), MemoryHandLog())
      val site = HttpServer.Site(Some(dir.toFile), Some("http://192.168.0.10:8080"))
      val binding =
        Await.result(HttpServer.start("127.0.0.1", 0, service, site = site), 10.seconds)
      val server = TestServer(binding.localAddress.getPort)
      for path <- Seq("/", "/t/ABC234") do assert(server.get(path)._2.contains("화면"), path)
      assertEquals(server.get("/assets/app.js"), (200, "script"))
      assertEquals(
        ujson.read(server.get("/api/config")._2)("publicUrl").str,
        "http://192.168.0.10:8080"
      )
      for path <- Seq("/api/test", "/api/test/scenarios", "/api/nothing", "/assets/../index.html")
      do assertEquals(server.get(path)._1, 404, path)
    finally
      system.terminate()
      Await.result(system.whenTerminated, 10.seconds): Unit
