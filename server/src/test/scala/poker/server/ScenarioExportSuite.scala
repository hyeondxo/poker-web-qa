package poker.server

import java.util.Random

import poker.engine.*
import poker.scenario.{Replay as EngineReplay, Scenario}

/** 뽑은 시나리오를 엔진에서 재생하면 원래와 같은 결과가 나온다(기능 22). */
class ScenarioExportSuite extends munit.FunSuite:

  /** 방의 결정 함수로 봇끼리 끝까지 두며 이벤트와 끝난 핸드의 기록을 모은다. 시간 초과와 레벨 변화도 섞는다. */
  private def play(seed: Long): (Vector[RoomEvent], Vector[HandRecord], Vector[Room]) =
    val random = Random(seed)
    var room = Room.empty
    var events = Vector.empty[RoomEvent]
    var records = Vector.empty[HandRecord]
    var ends = Vector.empty[Room]
    def save(made: Vector[RoomEvent]): Unit =
      made.foreach { event =>
        room = room.apply(event)
        events :+= event
        if event == RoomEvent.Game(Event.HandEnded) then
          records :+= HandRecord.of(room).get
          ends :+= room
      }
    def shuffled = Deck.shuffle(Deck.standard, random.nextInt(_))
    save(Room.create(room, 1).toOption.get)
    (1 to 2).foreach(n => save(Room.join(room, s"사람$n", s"hash$n").toOption.get))
    (1 to 3).foreach(_ => save(Room.addBot(room, 1).toOption.get))
    save(Room.start(room, 1, seed, 1 + random.nextInt(5), shuffled).toOption.get)
    var steps = 0
    while !room.game.finished && steps < 5000 do
      steps += 1
      if room.betweenHands then
        save(Room.advance(room, random.nextInt(20_000).toLong))
        save(Room.nextHand(room, shuffled))
      else
        val seat = room.toAct.get
        if random.nextInt(20) == 0 then
          save(Room.advance(room, 90_000))
          save(Room.forced(room, seat))
        else
          val view = SeatView.of("AAAAAA", room, seat, 0)
          val chosen = Bot.decide(view, Bot.random(seed, room.handNumber, room.turnNumber, seat))
          save(Room.advance(room, random.nextInt(3000).toLong))
          save(Room.act(room, seat, room.handNumber, room.turnNumber, chosen).toOption.get)
    assert(room.game.finished)
    (events, records, ends)

  private def replay(file: ujson.Value): ujson.Value =
    val scenario = Scenario.parse(ujson.write(file)).fold(message => fail(message), identity)
    EngineReplay.run(scenario).fold(message => fail(message), identity)

  private def stacks(values: Map[Int, Int]): Map[String, Int] =
    values.map((seat, chips) => seat.toString -> chips)

  test("뽑은 시나리오의 재생 결과가 핸드마다 원래 기록과 같음") {
    var sidePots = 0
    var levels = Set.empty[Int]
    for seed <- 1L to 8L do
      val (events, records, ends) = play(seed)
      val file = ScenarioExport.of("AAAAAA", events, None).toOption.get
      val hands = replay(file)("hands").arr
      assertEquals(hands.size, records.size)
      for ((replayed, original), end) <- hands.zip(records).zip(ends) do
        val summary = original.summary
        assertEquals(replayed("number").num.toInt, summary.hand)
        assertEquals(replayed("level").num.toInt, summary.level)
        assertEquals(replayed("positions")("button").num.toInt, summary.button)
        assertEquals(replayed("positions")("bigBlind").num.toInt, summary.bigBlind)
        assertEquals(replayed("board").arr.map(_.str).toVector, summary.board)
        assertEquals(
          replayed("stacks").obj.map((k, v) => k -> v.num.toInt).toMap,
          stacks(summary.stacks)
        )
        val won = replayed("pots").arr
          .flatMap(_("winners").arr)
          .groupMapReduce(_("seat").num.toInt)(_("amount").num.toInt)(_ + _)
        assertEquals(won.toMap, summary.winners)
        assertEquals(
          replayed("shown").arr.map(_.num.toInt).toVector,
          end.game.hand.get.shown.sorted
        )
        levels += summary.level
        if replayed("pots").arr.size > 1 then sidePots += 1
    assert(sidePots > 0, "사이드팟이 든 핸드가 있어야 함")
    assert(levels.size > 1, "레벨이 바뀌어야 함")
  }

  test("핸드 번호까지만 담고, 진행 중인 핸드는 번호를 적어야 담음") {
    val (events, records, _) = play(3)
    val three = ScenarioExport.of("AAAAAA", events, Some(3)).toOption.get
    assertEquals(three("hands").arr.size, 3)
    assertEquals(replay(three)("hands").arr.size, 3)

    // 둘째 핸드의 첫 행동에서 끊은 기록
    val cut = events.zipWithIndex.collect { case (RoomEvent.Game(_: Event.HandStarted), i) => i }(1)
    val acted = events.indexWhere(
      { case RoomEvent.Game(_: Event.PlayerActed) => true; case _ => false },
      cut
    )
    val midway = events.take(acted + 1)
    assertEquals(ScenarioExport.of("AAAAAA", midway, None).map(_("hands").arr.size), Right(1))
    val two = ScenarioExport.of("AAAAAA", midway, Some(2)).toOption.get
    assertEquals(two("hands").arr.size, 2)
    assertEquals(replay(two)("marks")("end")("handOver").bool, false)
    assert(records.size > 3)
  }

  test("없는 핸드와 시작하지 않은 방은 이유를 알림") {
    val (events, _, _) = play(5)
    assert(ScenarioExport.of("AAAAAA", events, Some(999)).isLeft)
    assert(ScenarioExport.of("AAAAAA", Vector.empty, None).isLeft)
    assert(ScenarioExport.of("AAAAAA", events.take(3), None).isLeft)
  }
