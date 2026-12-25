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

  /** 시작 칩을 정한 방. 버튼은 `button`, 블라인드는 50/100(레벨 2)이다. */
  private def stacked(button: Int, stacks: Int*): Room =
    val seats = stacks.indices.map(_ + 1)
    var room = after(Room.empty, Room.create(Room.empty, 3))
    for seat <- seats do room = after(room, Room.join(room, s"$seat", s"$seat"))
    val seating: Command.SeatPlayers =
      Command.SeatPlayers(seats.zip(stacks).toMap, level = 2)
    Room.begin(room, 1L, seating, button, Dice().deck()).foldLeft(room)(_.apply(_))

  private def pots(room: Room): List[(Int, List[Int])] =
    SeatView
      .of("ABC234", room, 1, 0)("hand")("pots")
      .arr
      .map(p => p("amount").num.toInt -> p("eligible").arr.map(_.num.toInt).toList)
      .toList

  test("라운드 도중의 팟은 올인 금액에서만 나눈다(Issue 48)"):
    val room = act(stacked(1, 3000, 3000, 3000, 1000), Action.Raise(1000))
    assertEquals(pots(room), List(1150 -> List(2, 3, 4)))

  test("올인이 여럿이고 더 크게 레이즈해도 팟은 올인 금액마다 하나다"):
    var room = stacked(6, 8000, 8000, 600, 1500, 2500, 8000)
    for amount <- List(600, 1500, 2500, 5000) do room = act(room, Action.Raise(amount))
    assertEquals(
      pots(room),
      List(
        2550 -> List(1, 2, 3, 4, 5, 6),
        2700 -> List(1, 2, 4, 5, 6),
        2000 -> List(1, 2, 5, 6),
        2500 -> List(1, 2, 6)
      )
    )
    // 블라인드 둘이 폴드하면 낸 50과 100은 아래층에 남고, 맞춘 사람이 없는 금액은 올인하지 않은 사람의 팟이다.
    room = act(act(room, Action.Fold), Action.Fold)
    assert(room.game.hand.exists(_.over))

  test("폴드한 사람의 올인하지 않은 금액은 층을 만들지 않는다"):
    var room = stacked(4, 3000, 3000, 600, 3000)
    // 3번이 600 올인, 4번이 콜, 1번(스몰 블라인드)이 폴드한다.
    room = List(Action.Raise(600), Action.Call, Action.Fold).foldLeft(room)(act)
    assertEquals(pots(room), List(1350 -> List(2, 3, 4)))
