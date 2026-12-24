package poker.server

class RoomHttpSuite extends munit.FunSuite:

  private def command(token: String, kind: String, extra: String = ""): String =
    s"""{"token":"$token","type":"$kind"$extra}"""

  private def error(result: (Int, ujson.Value)): String = result._2("error").str

  test("GET /health는 200과 OK를 돌려주고 없는 경로는 404다"):
    TestServer.using: server =>
      assertEquals(server.get("/health"), (200, "OK"))
      assertEquals(server.get("/unknown")._1, 404)

  test("방을 만들고 코드로 들어와 봇을 채운 뒤 방장이 시작한다"):
    TestServer.using: server =>
      val host = server.post("/api/rooms", """{"nickname":"가","levelMinutes":1}""")._2
      val code = host("code").str
      assertEquals(host("seat").num, 1.0)
      assert(host("token").str.matches("[0-9a-f]{32}"))

      val guest = server.post(s"/api/rooms/${code.toLowerCase}/join", """{"nickname":"나"}""")._2
      val commands = s"/api/rooms/$code/commands"
      assertEquals(
        error(server.post(commands, command(guest("token").str, "addBot"))),
        "NOT_HOST"
      )
      assertEquals(server.post(commands, command(host("token").str, "addBot"))._1, 200)
      assertEquals(
        server.post(commands, command(host("token").str, "removeBot", ""","seat":3"""))._1,
        200
      )
      assertEquals(server.post(commands, command(host("token").str, "start"))._1, 200)

      val (status, text) = server.get(s"/api/rooms/$code")
      assertEquals(status, 200)
      val room = ujson.read(text)
      assertEquals(room("started").bool, true)
      assertEquals(room("seats").arr.map(_("nickname").str).toList, List("가", "나"))
      // 공개 정보에는 토큰, 덱, 손패가 없다.
      assert(!text.contains(host("token").str) && !text.contains("token"), text)
      assert(!text.contains("deck") && !text.contains("hole"), text)
      assertEquals(
        error(server.post(s"/api/rooms/$code/join", """{"nickname":"다"}""")),
        "ALREADY_STARTED"
      )

  test("닉네임은 1~10자이고 같은 방에서 겹치면 거절하며 여섯 자리까지만 앉는다"):
    TestServer.using: server =>
      val host = server.post("/api/rooms", """{"nickname":"  Aa  "}""")._2
      val join = s"/api/rooms/${host("code").str}/join"
      assertEquals(error(server.post(join, """{"nickname":"aa"}""")), "DUPLICATE_NICKNAME")
      assertEquals(error(server.post(join, """{"nickname":"   "}""")), "INVALID_NICKNAME")
      assertEquals(error(server.post(join, """{"nickname":"12345678901"}""")), "INVALID_NICKNAME")
      for name <- List("1234567890", "다", "라", "마", "바") do
        assertEquals(server.post(join, s"""{"nickname":"$name"}""")._1, 200, name)
      assertEquals(error(server.post(join, """{"nickname":"사"}""")), "ROOM_FULL")

  test("보이는 글자가 없는 닉네임은 거절하고 묶은 이모지는 받으며 코드 포인트로 센다"):
    TestServer.using: server =>
      def create(name: String) =
        server.post("/api/rooms", ujson.write(ujson.Obj("nickname" -> name)))
      // 폭 없는 빈칸, 줄 바꿈 없는 빈칸, 전각 빈칸, 묶는 글자, 방향 표시, 한글 채움 글자, 점자 빈칸, 변형 선택자
      for name <- List(
          "\u200b",
          "\u200b\u200b",
          "\u00a0",
          "\u3000",
          "\u200d",
          "\u2060\u200e",
          "\u3164",
          "\u2800",
          "\ufe0f",
          " \u00a0\u200b "
        )
      do
        val (status, body) = create(name)
        assertEquals(status, 400, name.map(_.toInt.toHexString).mkString(" "))
        assertEquals(body("error").str, "INVALID_NICKNAME")
      // 사람 셋을 U+200D로 묶은 이모지(코드 포인트 5개)
      val family = "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67"
      assertEquals(create(family)._1, 200)
      assertEquals(create("\ud83d\ude00" * 10)._1, 200)
      assertEquals(create("\ud83d\ude00" * 11)._1, 400)
      assertEquals(create(family * 2)._1, 200)
      assertEquals(create(family * 2 + "a")._1, 400)
      // 앞뒤의 줄 바꿈 없는 빈칸도 빈칸으로 뺀다.
      val host = create("\u00a0Aa\u00a0")._2
      assertEquals(
        error(server.post(s"/api/rooms/${host("code").str}/join", """{"nickname":"aa"}""")),
        "DUPLICATE_NICKNAME"
      )

  test("방이 답하지 않으면 결과를 알 수 없다는 코드를 JSON으로 답한다"):
    TestServer.silent: server =>
      val (status, body) = server.post("/api/rooms", """{"nickname":"a"}""")
      assertEquals((status, body("error").str), (500, "RESULT_UNKNOWN"))
      val (got, text) = server.get("/api/rooms/ABC234")
      assertEquals((got, ujson.read(text)("error").str), (500, "RESULT_UNKNOWN"))
      for path <- List("/api/rooms/ABC234/hands", "/api/rooms/ABC234/hands/1/actions") do
        assertEquals(server.get(path), (500, """{"error":"RESULT_UNKNOWN"}"""), path)

  test("시작 전에 방장이 나가면 다음 자리의 사람이 방장이 된다"):
    TestServer.using: server =>
      val host = server.post("/api/rooms", """{"nickname":"가"}""")._2
      val code = host("code").str
      val commands = s"/api/rooms/$code/commands"
      server.post(commands, command(host("token").str, "addBot"))
      val guest = server.post(s"/api/rooms/$code/join", """{"nickname":"나"}""")._2
      assertEquals(server.post(commands, command(host("token").str, "leave"))._1, 200)
      assertEquals(ujson.read(server.get(s"/api/rooms/$code")._2)("host").num, 3.0)
      assertEquals(
        error(server.post(commands, command(host("token").str, "start"))),
        "INVALID_TOKEN"
      )
      assertEquals(server.post(commands, command(guest("token").str, "start"))._1, 200)

  test("혼자 바로 시작은 사람 1명과 봇 3명으로 곧바로 시작한다"):
    TestServer.using: server =>
      val ticket = server.post("/api/rooms", """{"nickname":"나","quick":true}""")._2
      val room = ujson.read(server.get(s"/api/rooms/${ticket("code").str}")._2)
      assertEquals(room("started").bool, true)
      assertEquals(room("seats").arr.map(_("bot").bool).toList, List(false, true, true, true))

  test("잘못된 요청과 없는 방을 거절한다"):
    TestServer.using: server =>
      assertEquals(error(server.post("/api/rooms", "[]")), "BAD_REQUEST")
      assertEquals(
        error(server.post("/api/rooms", """{"nickname":"가","levelMinutes":2}""")),
        "INVALID_LEVEL"
      )
      assertEquals(
        server.post("/api/rooms/ZZZZZZ/join", """{"nickname":"가"}""")._1,
        404
      )
      assertEquals(server.get("/api/rooms/abc")._1, 404)
