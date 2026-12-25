package poker.server

import java.net.URI
import java.net.http.{HttpClient, WebSocket}
import java.util.concurrent.{CompletionStage, LinkedBlockingQueue, TimeUnit}

/** 시험용 화면. 받은 메시지를 모두 모은다. */
final class Screen(port: Int, code: String, token: String):
  private val inbox = LinkedBlockingQueue[String]()
  var received = Vector.empty[String]

  private val socket = HttpClient
    .newHttpClient()
    .newWebSocketBuilder()
    .buildAsync(
      URI.create(s"ws://127.0.0.1:$port/ws/rooms/$code"),
      new WebSocket.Listener:
        private val text = StringBuilder()
        override def onText(ws: WebSocket, data: CharSequence, last: Boolean): CompletionStage[?] =
          text.append(data)
          if last then
            inbox.put(text.result())
            text.clear()
          ws.request(1)
          null
    )
    .join()

  /** 서버가 이 탭에 준 번호 */
  var order: Option[Long] = None

  send(ujson.Obj("type" -> "hello", "token" -> token))

  def send(message: ujson.Value): Unit =
    socket.sendText(ujson.write(message), true).join(): Unit

  /** 다음 메시지. 탭 번호와 신호는 따로 처리하고 건너뛴다. */
  def next(): ujson.Value =
    val text = inbox.poll(5, TimeUnit.SECONDS)
    assert(text != null, "메시지가 오지 않습니다")
    received :+= text
    val message = ujson.read(text)
    message("type").str match
      case "welcome" =>
        order = Some(message("order").num.toLong)
        next()
      case "ping" =>
        send(ujson.Obj("type" -> "pong"))
        next()
      case _ => message

  def until(done: ujson.Value => Boolean): ujson.Value =
    var message = next()
    var count = 0
    while !done(message) && count < 200 do
      message = next()
      count += 1
    assert(done(message), message.toString)
    message

  def close(): Unit = socket.abort()

class GameSocketSuite extends munit.FunSuite:

  private def start(server: TestServer): (String, Map[Int, String]) =
    val host = server.post("/api/rooms", """{"nickname":"가"}""")._2
    val code = host("code").str
    val guest = server.post(s"/api/rooms/$code/join", """{"nickname":"나"}""")._2
    server.post(
      s"/api/rooms/$code/commands",
      s"""{"token":"${host("token").str}","type":"start"}"""
    )
    (code, Map(1 -> host("token").str, 2 -> guest("token").str))

  private val cardPattern = "\"([2-9TJQKA][cdhs])\"".r

  private def act(state: ujson.Value, action: String): ujson.Obj =
    ujson.Obj(
      "type" -> "act",
      "hand" -> state("hand")("number"),
      "turn" -> state("hand")("turn"),
      "action" -> action
    )

  test("자리마다의 상태에 남의 손패와 덱이 없고, 공개한 패만 보인다"):
    TestServer.using: server =>
      val (code, tokens) = start(server)
      val screens = tokens.map((seat, token) => seat -> Screen(server.port, code, token))
      var states = screens.map((seat, screen) => seat -> screen.next())
      for (seat, state) <- states do
        val cards = state("seats").arr.map(s => s("seat").num.toInt -> s("cards")).toMap
        assertEquals(cards(seat).arr.size, 2)
        assertEquals(cards(3 - seat), ujson.Null)
      val mine =
        states.map((seat, state) => seat -> state("seats")(seat - 1)("cards").arr.map(_.str).toSet)

      // 프리플랍부터 리버까지 콜과 체크만 해서 쇼다운으로 간다.
      var steps = 0
      while !states(1)("hand")("over").bool && steps < 20 do
        val actor = states(1)("hand")("toAct").num.toInt
        val legal = states(actor)("hand")("legal")
        assertEquals(states(3 - actor)("hand")("legal"), ujson.Null)
        screens(actor).send(act(states(actor), if legal("check").bool then "check" else "call"))
        states = screens.map((seat, screen) => seat -> screen.until(_("type").str == "state"))
        steps += 1

      for (seat, screen) <- screens do
        val other = 3 - seat
        // 덱과 토큰은 상태가 아닌 메시지(welcome, ping)에도 없어야 한다.
        for text <- screen.received do
          assert(!text.contains("deck") && !text.contains("tokenHash"), text)
          assert(!tokens.values.exists(text.contains), "토큰이 메시지에 있음")
          assert(
            ujson.read(text)("type").str == "state" || cardPattern.findFirstIn(text).isEmpty,
            text
          )
        for text <- screen.received if ujson.read(text)("type").str == "state" do
          val message = ujson.read(text)
          val shown = message("hand")("events").arr.exists(e =>
            e("type").str == "reveal" ||
              (e("type").str == "show" && e("seat").num == other)
          )
          val seen = cardPattern.findAllMatchIn(text).map(_.group(1)).toSet
          if !shown then assert(seen.intersect(mine(other)).isEmpty, s"남의 손패가 보임: $text")
          // 보이는 카드는 내 손패, 보드, 공개한 패뿐이다.
          val board = message("hand")("board").arr.map(_.str).toSet
          val open = if shown then mine(other) else Set.empty[String]
          assert(seen.subsetOf(mine(seat) ++ board ++ open), s"덱의 카드가 보임: $text")
      screens.values.foreach(_.close())

  test("거절은 이유 코드로 알리고, 같은 차례의 두 번째 행동은 TOO_LATE다"):
    TestServer.using: server =>
      val (code, tokens) = start(server)
      val first = Screen(server.port, code, tokens(1))
      val state = first.next()
      val actor = state("hand")("toAct").num.toInt
      val turnScreen = if actor == 1 then first else Screen(server.port, code, tokens(actor))
      val idle = if actor == 1 then Screen(server.port, code, tokens(2)) else first
      val current = if actor == 1 then state else turnScreen.next()
      if actor == 1 then idle.next()

      idle.send(act(current, "fold"))
      assertEquals(idle.until(_("type").str == "rejected")("reason").str, "NOT_YOUR_TURN")
      val small = act(current, "raise")
      small("amount") = 51
      turnScreen.send(small)
      assertEquals(turnScreen.next()("reason").str, "BELOW_MINIMUM")
      turnScreen.send(act(current, "call"))
      turnScreen.send(act(current, "call"))
      assertEquals(turnScreen.until(_("type").str == "rejected")("reason").str, "TOO_LATE")
      List(turnScreen, idle).foreach(_.close())

  test("다시 접속하면 같은 자리의 같은 상태를 받고, 잘못된 토큰은 거절한다"):
    TestServer.using: server =>
      val (code, tokens) = start(server)
      val first = Screen(server.port, code, tokens(1))
      val state = first.next()
      first.close()
      val again = Screen(server.port, code, tokens(1)).next()
      assertEquals(again("you"), state("you"))
      assertEquals(again("seats"), state("seats"))
      val wrong = Screen(server.port, code, "0" * 32).next()
      assertEquals(wrong("type").str, "error")
      assertEquals(wrong("reason").str, "INVALID_TOKEN")

  test("ON08 같은 자리를 두 번 열면 앞 연결에 replaced가 가고, 앞 연결의 행동은 거절한다"):
    TestServer.using: server =>
      val (code, tokens) = start(server)
      val probe = Screen(server.port, code, tokens(1))
      val actor = probe.next()("hand")("toAct").num.toInt
      val first = if actor == 1 then probe else Screen(server.port, code, tokens(actor))
      val state = if actor == 1 then Screen(server.port, code, tokens(2)).next() else first.next()
      val second = Screen(server.port, code, tokens(actor))
      val current = second.next()
      assertEquals(first.until(_("type").str == "replaced")("type").str, "replaced")
      first.send(act(current, "call"))
      assertEquals(first.until(_("type").str == "rejected")("reason").str, "REPLACED_TAB")
      second.send(act(current, "call"))
      assert(second.until(_("type").str == "state")("hand")("turn").num > state("hand")("turn").num)
