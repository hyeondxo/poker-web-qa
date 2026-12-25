package poker.server

import scala.io.Source

import poker.engine.*

/** 저장 형식 1의 기록 읽기. 파일은 버전 1의 서버가 Cassandra에 실제로 쓴 사람 2명 판(닉네임과 토큰 해시만 바꿈)이다. */
class OldRecordsSuite extends munit.FunSuite:

  private def resource(name: String): String =
    Source.fromResource(s"records-v1/$name")(using scala.io.Codec.UTF8).mkString

  private lazy val events = resource("events.jsonl").linesIterator.map(ujson.read(_)).toVector

  private def replay(count: Int): Room =
    events.take(count).foldLeft(Room.empty)((room, json) => room.apply(Codec.readEvent(json)))

  test("버전 1의 이벤트로 핸드 중간의 판을 되살리고, 없던 값은 처음 값이다"):
    assert(events.forall(_("v").num == 1))
    val room = replay(events.size)
    assertEquals(room.handNumber, 2)
    assertEquals(Betting.toAct(room.game), Some(1))
    assertEquals(room.turnRemainingMillis, Room.TurnMillis)
    assertEquals(room.extraMillis(1), Room.ExtraMillis)
    assert(room.away.isEmpty && room.timeouts.isEmpty)
    assert(Room.act(room, 1, 2, room.turnNumber, Action.Check).isRight)

  test("버전 1의 스냅샷은 같은 지점까지의 이벤트와 같은 방이다"):
    val snapshot = Codec.readRoom(ujson.read(resource("snapshot.json")))
    val ends = (1 to events.size).filter(n =>
      events(n - 1).obj.get("event").exists(_("type").str == "handEnded")
    )
    assertEquals(snapshot, replay(ends.last))

  test("지금 버전으로 다시 쓰면 같은 값으로 읽힌다"):
    val room = replay(events.size)
    val written = Codec.room(room)
    assertEquals(written("v").num.toInt, Codec.Version)
    assertEquals(Codec.readRoom(ujson.read(ujson.write(written))), room)

  test("버전 2의 이벤트는 버전 3의 서버가 그대로 읽는다"):
    val events = Vector(
      RoomEvent.TurnSpent(1000),
      RoomEvent.TimedOut(2),
      RoomEvent.Paused(5),
      RoomEvent.Game(Event.HandEnded)
    )
    for event <- events do
      val json = Codec.event(event)
      json("v") = 2
      assertEquals(Codec.readEvent(json), event)
