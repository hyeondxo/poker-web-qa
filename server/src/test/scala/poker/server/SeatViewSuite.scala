package poker.server

import poker.engine.*

class SeatViewSuite extends munit.FunSuite:

  private def after(room: Room, decision: Room.Decision): Room =
    decision.fold(error => fail(error.code), _.foldLeft(room)(_.apply(_)))

  private def act(room: Room, action: Action): Room =
    val seat = Betting.toAct(room.game).get
    after(room, Room.act(room, seat, room.handNumber, room.turnNumber, action))

  test("행동 사건에는 항상 amount가 있고 핸드 기록과 같다"):
    var room = after(Room.empty, Room.create(Room.empty, 3))
    for name <- List("가", "나", "다") do room = after(room, Room.join(room, name, name))
    room = after(room, Room.start(room, 1, 1L, 1, Dice().deck()))

    val actions = Vector(
      // 프리플랍: 버튼 콜, 스몰 블라인드 폴드, 빅 블라인드 체크
      Action.Call,
      Action.Fold,
      Action.Check,
      // 플랍: 벳, 레이즈, 콜
      Action.Bet(100),
      Action.Raise(200),
      Action.Call
    ) ++ Vector.fill(4)(Action.Check)
    room = actions.foldLeft(room)(act)

    val events = SeatView.of("ABC234", room, 1, 0)("hand")("events").arr
    val shown = events.filter(_("type").str == "action")
    assertEquals(
      shown.map(_.obj.get("amount").map(_.num.toInt)).toList,
      List(50, 25, 50, 100, 200, 200, 0, 0, 0, 0).map(Some(_))
    )
    assertEquals(
      shown.map(_("amount").num.toInt).toList,
      HandRecord.of(room).get.actions.map(_.amount).toList
    )
