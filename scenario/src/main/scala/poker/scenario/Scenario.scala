package poker.scenario

import poker.engine.{Action, Card}

/** 시나리오 파일(docs/scenario-format.md)의 내용. 엔진의 재생과 서버의 테스트 모드가 함께 읽는다. */
final case class Scenario(
    name: String,
    seats: Vector[SeatEntry],
    button: Int,
    level: Int,
    levelDurationSec: Int,
    levelRemainingSec: Int,
    hands: Vector[HandEntry]
)

final case class SeatEntry(
    seat: Int,
    stack: Int,
    human: Boolean,
    connected: Boolean,
    extraTimeSec: Int,
    away: Boolean = false
)

/** @param deck 파일에 적은 카드 */
final case class HandEntry(deck: Vector[Card], events: Vector[Step])

enum Step:
  case Act(seat: Int, action: Action, tab: String = Scenario.MainTab)

  /** @param from
    *   실제로 메시지를 보내는 연결의 자리
    * @param invalidToken
    *   발급한 적 없는 토큰을 씀
    * @param lastTurn
    *   그 자리가 마지막으로 끝낸 차례의 번호를 씀
    */
  case Attempt(
      id: String,
      seat: Int,
      action: Action,
      tab: String,
      from: Int,
      invalidToken: Boolean,
      lastTurn: Boolean
  )
  case Advance(seconds: Int)
  case Mark(name: String)

  // 아래는 서버에서만 재생한다.
  case Disconnect(seat: Int)
  case Connect(seat: Int, tab: String)
  case Leave(seat: Int)
  case Return(seat: Int)
  case ServerRestart

object Scenario:

  private type Read[A] = Either[String, A]

  /** 모든 사건이 끝난 뒤의 상태를 적는 이름 */
  val EndMark = "end"

  /** 시작할 때 접속한 사람의 탭 이름이고 `tab`을 적지 않았을 때의 값 */
  val MainTab = "main"

  private val ServerOnlyEvents =
    Set("disconnect", "connect", "leave", "return", "serverRestart")

  private val TabName = "[A-Za-z0-9]{1,20}".r

  /** 파일의 글을 읽는다. 잘못됐거나 엔진이 재생할 수 없으면 이유를 돌려준다. */
  def parse(text: String): Read[Scenario] = read(text, server = false)

  /** 서버의 테스트 모드에서 읽는다. 서버에서만 쓰는 사건과 칸, 자리 비움, 접속한 사람이 없는 상황을 받는다. */
  def parseForServer(text: String): Read[Scenario] = read(text, server = true)

  private def read(text: String, server: Boolean): Read[Scenario] =
    scala.util
      .Try(ujson.read(text))
      .toEither
      .left
      .map(error => s"JSON이 아닙니다: ${error.getMessage}")
      .flatMap(root => scenario(Fields("파일", root, server)))

  /** 객체 하나의 칸을 읽는다. `where`는 오류에 적는 위치다. */
  private final case class Fields(where: String, value: ujson.Value, server: Boolean):
    def fail(message: String): Left[String, Nothing] = Left(s"$where: $message")

    def only(names: String*): Read[Unit] =
      value.objOpt.fold(fail("객체가 아닙니다")) { obj =>
        obj.keys.find(!names.contains(_)) match
          case Some(name) => fail(s"모르는 칸 $name")
          case None       => Right(())
      }

    def get(name: String): Option[ujson.Value] = value.objOpt.flatMap(_.get(name))

    private def typed[A](name: String, kind: String)(read: ujson.Value => Option[A]): Read[A] =
      get(name)
        .toRight(s"$where: $name 칸이 없습니다")
        .flatMap(read(_).toRight(s"$where: $name 칸은 $kind 값이어야 합니다"))

    def string(name: String): Read[String] = typed(name, "글자")(_.strOpt)
    def array(name: String): Read[Vector[ujson.Value]] =
      typed(name, "목록")(_.arrOpt.map(_.toVector))

    def whole(name: String): Read[Double] =
      typed(name, "정수")(_.numOpt.filter(n => n == math.rint(n)))

    def int(name: String, min: Int, max: Int): Read[Int] =
      whole(name).flatMap { n =>
        if n >= min && n <= max then Right(n.toInt)
        else fail(s"$name 칸은 $min 이상 $max 이하여야 합니다")
      }

    def optional[A](name: String, default: A)(read: => Read[A]): Read[A] =
      if get(name).isDefined then read else Right(default)

    def boolean(name: String, default: Boolean): Read[Boolean] =
      optional(name, default)(typed(name, "참/거짓")(_.boolOpt))

  private def each[A, B](items: Vector[A])(read: (A, Int) => Read[B]): Read[Vector[B]] =
    items.zipWithIndex.foldLeft[Read[Vector[B]]](Right(Vector.empty)) { case (done, (item, i)) =>
      done.flatMap(list => read(item, i).map(list :+ _))
    }

  private def require(condition: Boolean, message: => String): Read[Unit] =
    Either.cond(condition, (), message)

  private def scenario(file: Fields): Read[Scenario] =
    for
      _ <- file.only(
        "formatVersion",
        "name",
        "seats",
        "button",
        "level",
        "levelDurationSec",
        "levelRemainingSec",
        "hands"
      )
      _ <- file.int("formatVersion", 1, 1)
      name <- file.string("name")
      _ <- require(name.length >= 1 && name.length <= 50, "name은 1~50자입니다")
      seatValues <- file.array("seats")
      seats <- each(seatValues)((value, i) => seat(Fields(s"seats[$i]", value, file.server)))
      _ <- require(seats.size >= 2 && seats.size <= 9, "seats는 2~9개입니다")
      _ <- require(seats.map(_.seat).distinct.size == seats.size, "자리 번호가 겹칩니다")
      _ <- require(seats.count(_.stack > 0) >= 2, "칩이 있는 자리가 2개 이상이어야 합니다")
      // ON11(접속한 사람이 0명이면 멈춤)은 서버의 일이다.
      humans = seats.filter(s => s.human && s.stack > 0)
      _ <- require(
        file.server || humans.isEmpty || seats.exists(s => s.human && s.connected),
        "접속한 사람이 없는 상황(ON11)은 엔진에서 재생할 수 없습니다"
      )
      button <- file.int("button", 1, 9)
      _ <- require(seats.exists(s => s.seat == button && s.stack > 0), "button은 칩이 있는 자리여야 합니다")
      level <- file.int("level", 1, 11)
      duration <- file.optional("levelDurationSec", 180)(
        file.int("levelDurationSec", 1, Int.MaxValue)
      )
      remaining <- file.optional("levelRemainingSec", duration)(
        file.int("levelRemainingSec", 1, duration)
      )
      handValues <- file.array("hands")
      _ <- require(handValues.nonEmpty, "hands는 1개 이상입니다")
      hands <- each(handValues)((value, i) => hand(Fields(s"hands[$i]", value, file.server)))
      names = hands.flatMap(_.events).collect { case Step.Mark(name) => name }
      _ <- require(
        names.distinct.size == names.size && !names.contains(EndMark),
        s"mark의 이름은 겹치지 않아야 하고 $EndMark 는 쓸 수 없습니다"
      )
      ids = hands.flatMap(_.events).collect { case attempt: Step.Attempt => attempt.id }
      _ <- require(ids.distinct.size == ids.size, "attempt의 id가 겹칩니다")
    yield Scenario(name, seats, button, level, duration, remaining, hands)

  private def seat(fields: Fields): Read[SeatEntry] =
    for
      _ <- fields.only("seat", "stack", "kind", "connected", "extraTimeSec", "away")
      number <- fields.int("seat", 1, 9)
      stack <- fields.int("stack", 0, Int.MaxValue)
      kind <- fields.optional("kind", "human")(fields.string("kind"))
      _ <- require(kind == "human" || kind == "bot", s"${fields.where}: kind는 human이나 bot입니다")
      connected <- fields.boolean("connected", true)
      extra <- fields.optional("extraTimeSec", 60)(fields.int("extraTimeSec", 0, 60))
      away <- fields.boolean("away", false)
      // ON03(자리 비움의 자동 행동)은 서버의 일이다. 무시하고 재생하면 결과가 달라진다.
      _ <- require(
        fields.server || !away,
        s"${fields.where}: 자리 비움(away)은 엔진에서 재생할 수 없습니다"
      )
    yield SeatEntry(number, stack, kind == "human", connected, extra, away)

  private def hand(fields: Fields): Read[HandEntry] =
    for
      _ <- fields.only("deck", "events")
      cardValues <- fields.array("deck")
      cards <- each(cardValues) { (value, i) =>
        value.strOpt.flatMap(Card.parse).toRight(s"${fields.where}.deck[$i]: 카드가 아닙니다")
      }
      _ <- require(cards.distinct.size == cards.size, s"${fields.where}: 덱에 같은 카드가 있습니다")
      eventValues <- fields.array("events")
      events <- each(eventValues) { (value, i) =>
        step(Fields(s"${fields.where}.events[$i]", value, fields.server))
      }
    yield HandEntry(cards, events)

  private def step(fields: Fields): Read[Step] =
    fields.string("type").flatMap {
      case "action" =>
        for
          _ <- fields.only("type", "seat", "action", "amount", "tab")
          seat <- fields.int("seat", 1, 9)
          _ <- serverOnly(fields, "tab", _.strOpt.contains(MainTab))
          tab <- tab(fields)
          action <- action(fields, minimum = Some(1))
        yield Step.Act(seat, action, tab)
      case "attempt" =>
        for
          _ <- fields.only("type", "id", "seat", "action", "amount", "tab", "from", "token", "turn")
          id <- fields.string("id")
          seat <- fields.int("seat", 1, 9)
          _ <- serverOnly(fields, "tab", _.strOpt.contains(MainTab))
          _ <- serverOnly(fields, "from", _.numOpt.contains(seat.toDouble))
          _ <- serverOnly(fields, "token", _ => false)
          _ <- serverOnly(fields, "turn", _.strOpt.contains("current"))
          tab <- tab(fields)
          from <- fields.optional("from", seat)(fields.int("from", 1, 9))
          token <- fields.optional("token", "")(fields.string("token"))
          _ <- require(
            fields.get("token").isEmpty || token == "invalid",
            s"${fields.where}: token은 invalid만 씁니다"
          )
          turn <- fields.optional("turn", "current")(fields.string("turn"))
          _ <- require(
            turn == "current" || turn == "last",
            s"${fields.where}: turn은 current나 last입니다"
          )
          action <- action(fields, minimum = None)
        yield Step.Attempt(id, seat, action, tab, from, token == "invalid", turn == "last")
      case "advance" =>
        for
          _ <- fields.only("type", "seconds")
          seconds <- fields.int("seconds", 1, Int.MaxValue)
        yield Step.Advance(seconds)
      case "mark" =>
        for
          _ <- fields.only("type", "name")
          name <- fields.string("name")
        yield Step.Mark(name)
      case other if ServerOnlyEvents(other) && !fields.server =>
        fields.fail(s"$other 는 서버에서만 재생합니다")
      case "disconnect" => bySeat(fields)(Step.Disconnect(_))
      case "leave"      => bySeat(fields)(Step.Leave(_))
      case "return"     => bySeat(fields)(Step.Return(_))
      case "connect"    =>
        for
          _ <- fields.only("type", "seat", "tab")
          seat <- fields.int("seat", 1, 9)
          tab <- tab(fields)
        yield Step.Connect(seat, tab)
      case "serverRestart" => fields.only("type").map(_ => Step.ServerRestart)
      case other           => fields.fail(s"모르는 type $other")
    }

  private def bySeat(fields: Fields)(step: Int => Step): Read[Step] =
    fields.only("type", "seat").flatMap(_ => fields.int("seat", 1, 9)).map(step)

  private def tab(fields: Fields): Read[String] =
    fields.optional("tab", MainTab)(fields.string("tab")).flatMap {
      case name @ TabName() => Right(name)
      case _                => fields.fail("tab은 영문자와 숫자 1~20자입니다")
    }

  /** 서버에서만 쓰는 칸은 엔진에서는 기본값일 때만 받는다. */
  private def serverOnly(
      fields: Fields,
      name: String,
      isDefault: ujson.Value => Boolean
  ): Read[Unit] =
    require(
      fields.server || fields.get(name).forall(isDefault),
      s"${fields.where}: $name 칸은 서버에서만 씁니다"
    )

  /** `minimum`은 amount의 가장 작은 값이고 없으면 음수도 받는다(attempt). Int를 넘는 값은 끝 값으로 줄인다. */
  private def action(fields: Fields, minimum: Option[Int]): Read[Action] =
    def amount: Read[Int] =
      fields.whole("amount").flatMap { n =>
        // Double에서 Int로 바꾸면 범위를 넘는 값은 끝 값이 된다.
        minimum.filter(n < _) match
          case Some(min) => fields.fail(s"amount는 $min 이상입니다")
          case None      => Right(n.toInt)
      }
    def without(action: Action): Read[Action] =
      if fields.get("amount").isDefined then fields.fail("amount는 bet과 raise에만 씁니다")
      else Right(action)
    fields.string("action").flatMap {
      case "fold"  => without(Action.Fold)
      case "check" => without(Action.Check)
      case "call"  => without(Action.Call)
      case "bet"   => amount.map(Action.Bet(_))
      case "raise" => amount.map(Action.Raise(_))
      case other   => fields.fail(s"모르는 action $other")
    }
