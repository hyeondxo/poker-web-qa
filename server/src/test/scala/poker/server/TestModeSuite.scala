package poker.server

import java.net.URI
import java.net.http.{HttpClient, WebSocket}
import java.util.concurrent.{CompletionStage, Executors, LinkedBlockingQueue, TimeUnit}
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import scala.io.Source

/** 테스트 모드(기능 23). 시나리오의 모든 사건을 실제 WebSocket으로 재생한다(저장은 메모리). */
class TestModeSuite extends munit.FunSuite:

  override val munitTimeout: Duration = 2.minutes

  private val AllEvents =
    Source.fromResource("scenarios/all-events.json")(using scala.io.Codec.UTF8).mkString

  private def seats(value: ujson.Value): Vector[Int] = value.arr.map(_.num.toInt).toVector

  test("테스트 모드가 꺼져 있으면 /api/test 아래의 주소가 모두 404"):
    TestServer.using { server =>
      assertEquals(server.get("/api/test")._1, 404)
      assertEquals(server.get("/api/test/scenarios")._1, 404)
      assertEquals(server.postRaw("/api/test/scenarios", AllEvents)._1, 404)
      assertEquals(server.postRaw("/api/test/scenarios?stopAt=start", AllEvents)._1, 404)
      assertEquals(ujson.read(server.get("/api/config")._2)("testMode").bool, false)
    }

  test("막 켠 서버에 시나리오를 한꺼번에 48개 넣어도 모두 200(Issue 51)"):
    val scenario =
      """{"formatVersion":1,"name":"p","seats":[{"seat":1,"stack":3000},{"seat":2,"stack":3000}],
        |"button":1,"level":2,
        |"hands":[{"deck":[],"events":[{"type":"action","seat":1,"action":"fold"}]}]}""".stripMargin
    TestServer.testing { server =>
      val pool = Executors.newFixedThreadPool(48)
      try
        given ExecutionContext = ExecutionContext.fromExecutor(pool)
        val posts = Vector.fill(48)(Future(server.postRaw("/api/test/scenarios", scenario)._1))
        val statuses = Await.result(Future.sequence(posts), 90.seconds)
        assertEquals(statuses, Vector.fill(48)(200))
      finally pool.shutdown()
    }

  test("ON01 ON03 ON05 ON07 ON08 ON09 ON10 ON11 모든 사건을 재생해 5절의 기록을 받음"):
    TestServer.testing { server =>
      val (status, body) = server.postRaw("/api/test/scenarios", AllEvents)
      assertEquals(status, 200, body)
      val result = ujson.read(body)
      val record = result("record")

      val reasons = record("attempts").obj.map((id, a) => id -> a("reason").strOpt).toMap
      assertEquals(
        reasons,
        Map(
          "bad-token" -> Some("INVALID_TOKEN"),
          "late" -> Some("TOO_LATE"),
          "not-turn" -> Some("NOT_YOUR_TURN"),
          "other-name" -> Some("INVALID_TOKEN"),
          "old-tab" -> Some("REPLACED_TAB"),
          "below-minimum" -> Some("BELOW_MINIMUM"),
          "too-many-chips" -> Some("INSUFFICIENT_CHIPS"),
          "bot" -> None
        )
      )

      val marks = record("marks")
      def mark(name: String) = marks(name)
      assertEquals(seats(mark("start")("away")), Vector(5))
      assertEquals(seats(mark("start")("connected")), Vector(1, 2, 5))
      assertEquals(mark("start")("extraTimeSec")("4").num, 10.0)
      assertEquals(mark("start")("level")("remainingSec").num, 100.0)
      assertEquals(mark("extra-time")("turnRemainingSec").num, 0.0)
      assertEquals(mark("extra-time")("extraTimeSec")("4").num, 5.0)
      assertEquals(seats(mark("cut")("connected")), Vector(1, 4, 5))
      assertEquals(mark("cut")("turnRemainingSec").num, 15.0)
      assertEquals(seats(mark("back")("connected")), Vector(1, 2, 4, 5))
      assertEquals(mark("back")("turnRemainingSec").num, 15.0)
      assertEquals(mark("restarted")("status").str, "paused")
      assertEquals(seats(mark("restarted")("connected")), Vector.empty[Int])
      assertEquals(mark("resumed")("status").str, "running")
      assertEquals(mark("resumed")("turnRemainingSec").num, 30.0)
      assertEquals(mark("resumed")("street").str, "flop")
      assertEquals(mark("resumed")("potTotal").num, 150.0)
      assertEquals(seats(mark("left")("away")), Vector(2))
      assertEquals(mark("left")("toAct").num, 3.0)
      assertEquals(mark("second-hand")("handLevel").num, 2.0)
      assertEquals(mark("paused")("status").str, "paused")
      assertEquals(mark("end")("status").str, "aborted")
      assert(mark("end")("ranks").isNull && mark("end")("toAct").isNull)
      assertEquals(record("hands").arr.size, 1)
      assertEquals(record("hands")(0)("board").arr.size, 5)
      assertEquals(result("links").obj.keys.toVector, Vector("1", "2", "4", "5"))
    }

  test("같은 파일은 언제나 같은 기록"):
    TestServer.testing { server =>
      def record = ujson.read(server.postRaw("/api/test/scenarios", AllEvents)._2)("record")
      assertEquals(record, record)
    }

  test("mark에서 멈추면 그 상태의 화면을 링크로 열고, 열기 전에는 시간이 흐르지 않음"):
    TestServer.testing { server =>
      val result = ujson.read(server.postRaw("/api/test/scenarios?stopAt=back", AllEvents)._2)
      assertEquals(
        result("record")("marks").obj.keys.toVector,
        Vector("start", "extra-time", "cut", "back", "end")
      )
      val code = result("code").str
      val token = result("links")("2").str.split('#')(1)
      Thread.sleep(1200)
      val state = firstState(server.port, code, token)
      assertEquals(state("hand")("toAct").num, 2.0)
      // 링크를 열기 전에 기다린 1.2초는 세지 않는다. 연 뒤에 흐른 몇 밀리초만 빠진다.
      val remaining = state("hand")("turnRemainingMs").num
      assert(remaining > 14000 && remaining <= 15000, remaining.toString)
    }

  test("잘못된 파일, 거절된 action, 없는 stopAt은 이유를 알림"):
    TestServer.testing { server =>
      def error(body: String, query: String = ""): String =
        val (status, text) = server.postRaw(s"/api/test/scenarios$query", body)
        assertEquals(status, 400, text)
        ujson.read(text)("message").str
      assert(error("{}").nonEmpty)
      val bad = """{"formatVersion":1,"name":"x","button":1,"level":1,
        "seats":[{"seat":1,"stack":100},{"seat":2,"stack":100}],
        "hands":[{"deck":[],"events":[{"type":"action","seat":2,"action":"fold"}]}]}"""
      assert(error(bad).contains("NOT_YOUR_TURN"))
      assert(error(AllEvents, "?stopAt=nothing").contains("nothing"))
    }

  /** 화면처럼 접속해 처음 받는 `state` */
  private def firstState(port: Int, code: String, token: String): ujson.Value =
    val received = LinkedBlockingQueue[String]()
    val listener = new WebSocket.Listener:
      private val text = StringBuilder()
      override def onText(
          socket: WebSocket,
          data: CharSequence,
          last: Boolean
      ): CompletionStage[?] =
        text.append(data)
        if last then
          received.put(text.result())
          text.clear()
        socket.request(1)
        null
    val socket = HttpClient
      .newHttpClient()
      .newWebSocketBuilder()
      .buildAsync(URI.create(s"ws://127.0.0.1:$port/ws/rooms/$code"), listener)
      .get(5, TimeUnit.SECONDS)
    try
      socket.sendText(ujson.write(ujson.Obj("type" -> "hello", "token" -> token)), true)
      Iterator
        .continually(ujson.read(received.poll(5, TimeUnit.SECONDS)))
        .find(_("type").str == "state")
        .get
    finally socket.abort()
