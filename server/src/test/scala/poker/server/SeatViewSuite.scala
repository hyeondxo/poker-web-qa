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

  test("toCall은 차례를 기다리는 자리에만 있고 콜하려면 더 낼 금액이다"):
    var room = after(Room.empty, Room.create(Room.empty, 3))
    for name <- List("가", "나", "다") do room = after(room, Room.join(room, name, name))
    room = after(room, Room.start(room, 1, 1L, 1, Dice().deck()))

    def toCall = (1 to 3).map { seat =>
      val value = SeatView.of("ABC234", room, seat, 0)("hand")("toCall")
      Option.unless(value.isNull)(value.num.toInt)
    }.toList

    // 1번이 버튼(차례), 2번이 스몰 블라인드, 3번이 빅 블라인드
    assertEquals(toCall, List(None, Some(25), Some(0)))
    room = act(room, Action.Raise(200))
    assertEquals(toCall, List(Some(0), None, Some(150)))
    // 폴드한 자리는 고를 것이 없다.
    room = act(room, Action.Fold)
    assertEquals(toCall, List(Some(0), None, None))
