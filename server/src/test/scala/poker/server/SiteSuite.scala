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
      assertEquals(server.get("/assets/../index.html")._1, 404)
      // 없는 주소는 어떤 방법으로 불러도 404다(Issue 50).
      val methods = Seq("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
      val missing = Seq(
        "/api",
        "/api/test",
        "/api/test/scenarios",
        "/api/test/scenarios?stopAt=start",
        "/api/nothing",
        "/api/rooms/ABC234/nothing"
      )
      val answers =
        for
          method <- methods
          path <- missing
        yield (method, path, server.status(method, path))
      assertEquals(answers.filter(_._3 != 404), Seq.empty)
      // 있는 주소에 틀린 방법을 쓰면 405다.
      for (method, path) <- Seq("POST" -> "/", "POST" -> "/t/ABC234", "POST" -> "/api/config")
      do assertEquals(server.status(method, path), 405, path)
      assertEquals(server.status("DELETE", "/api/rooms/ABC234"), 405)
    finally
      system.terminate()
      Await.result(system.whenTerminated, 10.seconds): Unit
