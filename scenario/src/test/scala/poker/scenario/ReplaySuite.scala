package poker.scenario

class ReplaySuite extends munit.FunSuite:

  private def replay(text: String): Either[String, ujson.Obj] =
    Scenario.parse(text).flatMap(Replay.run)

  /** 헤즈업 한 핸드. 1번이 버튼이고 50/100이다. */
  private def headsUp(events: String, more: String = ""): String =
    s"""{
      "formatVersion": 1, "name": "test", "button": 1, "level": 2,
      "seats": [{ "seat": 1, "stack": 3000 }, { "seat": 2, "stack": 500 }],
      "hands": [{ "deck": ["As", "Kd", "Ah", "Qd", "2c", "7h", "9d", "Js", "3c"],
                  "events": [$events] } $more]
    }"""

  private val call = """{ "type": "action", "seat": 1, "action": "call" }"""
  private val check = """{ "type": "action", "seat": 2, "action": "check" }"""
  private val bet = """{ "type": "action", "seat": 1, "action": "bet", "amount": 1000 }"""

  test("R12 형식 문서의 예시를 재생하면 콜되지 않은 600이 돌아간다"):
    val events = Seq(
      call,
      check,
      check,
      bet,
      """{ "type": "mark", "name": "before-call" }""",
      """{ "type": "action", "seat": 2, "action": "call" }"""
    )
    val record = replay(headsUp(events.mkString(","))).toOption.get
    val before = record("marks")("before-call")
    assertEquals(before("potTotal").num, 1200.0)
    assertEquals(before("legal")("callTo").num, 400.0)
    val hand = record("hands")(0)
    assertEquals(hand("refunds"), ujson.read("""[{ "seat": 1, "amount": 600 }]"""))
    assertEquals(
      hand("pots"),
      ujson.read(
        """[{ "amount": 1000, "eligible": [1, 2], "winners": [{ "seat": 2, "amount": 1000 }] }]"""
      )
    )
    assertEquals(hand("stacks"), ujson.read("""{ "1": 2500, "2": 1000 }"""))
    assertEquals(record("marks")("end")("handOver").bool, true)

  test("attempt의 거절 이유를 적고 계속 재생하며 advance로 레벨이 오른다"):
    val events = Seq(
      """{ "type": "attempt", "id": "a", "seat": 2, "action": "check" }""",
      """{ "type": "attempt", "id": "b", "seat": 1, "action": "raise", "amount": 150 }""",
      """{ "type": "advance", "seconds": 200 }""",
      call
    )
    val record = replay(headsUp(events.mkString(","))).toOption.get
    assertEquals(
      record("attempts"),
      ujson.read(
        """{ "a": { "accepted": false, "reason": "NOT_YOUR_TURN" },
             "b": { "accepted": false, "reason": "BELOW_MINIMUM" } }"""
      )
    )
    val end = record("marks")("end")
    assertEquals(end("level"), ujson.read("""{ "number": 3, "remainingSec": 160 }"""))
    assertEquals(end("handLevel").num, 2.0)
    assertEquals(end("toAct").num, 2.0)

  test("거절된 action, 끝나지 않은 핸드 뒤의 핸드, 서버에서만 쓰는 사건은 오류다"):
    assert(replay(headsUp(check)).left.exists(_.contains("NOT_YOUR_TURN")))
    assert(replay(headsUp(call, """, { "deck": [], "events": [] }""")).isLeft)
    assert(replay(headsUp("""{ "type": "leave", "seat": 1 }""")).isLeft)

  test("Issue 12: attempt의 32비트를 넘는 음수 금액은 끝 값으로 줄여 거절로 기록한다"):
    for
      action <- Seq("raise", "bet")
      amount <- Seq("-2147483649", "-2147483648", "-1e19", "-1e400", "2147483648", "1e400")
    do
      val event =
        s"""{ "type": "attempt", "id": "a", "seat": 1, "action": "$action", "amount": $amount }"""
      val record = replay(headsUp(event))
      assert(record.isRight, s"$action $amount: $record")
      assertEquals(record.toOption.get("attempts")("a")("accepted").bool, false, s"$action $amount")

  test("Issue 12: 받아들여져야 하는 action의 큰 음수 금액은 여전히 오류다"):
    val event = """{ "type": "action", "seat": 1, "action": "raise", "amount": -2147483649 }"""
    assert(replay(headsUp(event)).left.exists(_.contains("amount는 1 이상")))
