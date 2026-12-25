package poker.server

import scala.collection.immutable.SortedMap

import poker.engine.*

/** 저장 형식. 읽을 수 있는 JSON이고 버전 번호(`v`)가 있다.
  *
  * `HandStarted`에는 레벨 번호만 있으므로 블라인드 표(`Blinds.levels`)를 바꾸면 옛 기록이 달라진다. 표를 바꾸거나 형식을 바꿀 때는
  * `Version`을 올리고 옛 버전을 읽는 길을 남긴다.
  */
object Codec:
  /** 2: 차례의 시간, 추가 시간, 자리 비움, 멈춤과 중단. 1의 기록은 그 값이 처음 값인 것으로 읽는다. 3: `preset` 이벤트(테스트 모드). 2의 기록은
    * 그대로 읽는다.
    */
  val Version = 3

  def event(value: RoomEvent): ujson.Obj =
    val json = value match
      case RoomEvent.Created(duration)    => ujson.Obj("type" -> "created", "levelSec" -> duration)
      case RoomEvent.Seated(seat, player) =>
        ujson.Obj("type" -> "seated", "seat" -> seat, "player" -> playerJson(player))
      case RoomEvent.Unseated(seat) => ujson.Obj("type" -> "unseated", "seat" -> seat)
      case RoomEvent.Started(seed)  => ujson.Obj("type" -> "started", "botSeed" -> seed.toString)
      case RoomEvent.Game(happened) => ujson.Obj("type" -> "game", "event" -> gameEvent(happened))
      case RoomEvent.TurnSpent(millis) =>
        ujson.Obj("type" -> "turnSpent", "millis" -> millis.toDouble)
      case RoomEvent.TimedOut(seat)      => ujson.Obj("type" -> "timedOut", "seat" -> seat)
      case RoomEvent.AwayActed(seat)     => ujson.Obj("type" -> "awayActed", "seat" -> seat)
      case RoomEvent.Chose(seat)         => ujson.Obj("type" -> "chose", "seat" -> seat)
      case RoomEvent.Returned(seat)      => ujson.Obj("type" -> "returned", "seat" -> seat)
      case RoomEvent.WentAway(seat)      => ujson.Obj("type" -> "wentAway", "seat" -> seat)
      case RoomEvent.Paused(at)          => ujson.Obj("type" -> "paused", "at" -> at.toDouble)
      case RoomEvent.Resumed             => ujson.Obj("type" -> "resumed")
      case RoomEvent.Aborted             => ujson.Obj("type" -> "aborted")
      case RoomEvent.Closed              => ujson.Obj("type" -> "closed")
      case RoomEvent.Preset(spent, away) =>
        ujson.Obj(
          "type" -> "preset",
          "extraSpentMs" -> longMap(spent),
          "away" -> ints(away.toVector.sorted)
        )
    json("v") = Version
    json

  def readEvent(json: ujson.Value): RoomEvent =
    checkVersion(json)
    json("type").str match
      case "created"   => RoomEvent.Created(int(json("levelSec")))
      case "seated"    => RoomEvent.Seated(int(json("seat")), readPlayer(json("player")))
      case "unseated"  => RoomEvent.Unseated(int(json("seat")))
      case "started"   => RoomEvent.Started(json("botSeed").str.toLong)
      case "game"      => RoomEvent.Game(readGameEvent(json("event")))
      case "turnSpent" => RoomEvent.TurnSpent(json("millis").num.toLong)
      case "timedOut"  => RoomEvent.TimedOut(int(json("seat")))
      case "awayActed" => RoomEvent.AwayActed(int(json("seat")))
      case "chose"     => RoomEvent.Chose(int(json("seat")))
      case "returned"  => RoomEvent.Returned(int(json("seat")))
      case "wentAway"  => RoomEvent.WentAway(int(json("seat")))
      case "paused"    => RoomEvent.Paused(json("at").num.toLong)
      case "resumed"   => RoomEvent.Resumed
      case "aborted"   => RoomEvent.Aborted
      case "closed"    => RoomEvent.Closed
      case "preset"    =>
        RoomEvent.Preset(
          json("extraSpentMs").obj.map((k, v) => k.toInt -> v.num.toLong).toMap,
          readInts(json("away")).toSet
        )
      case other => sys.error(s"모르는 기록 $other")

  /** 스냅샷 */
  def room(value: Room): ujson.Obj =
    ujson.Obj(
      "v" -> Version,
      "levelSec" -> value.levelDurationSec,
      "seats" -> ujson.Arr.from(value.seats.map { (seat, player) =>
        ujson.Arr(seat, playerJson(player))
      }),
      "host" -> optional(value.host)(ujson.Num(_)),
      "botSeed" -> optional(value.botSeed)(seed => ujson.Str(seed.toString)),
      "game" -> gameState(value.game),
      "handEvents" -> ujson.Arr.from(value.handEvents.map(gameEvent)),
      "turnMs" -> value.turnRemainingMillis.toDouble,
      "extraSpentMs" -> longMap(value.extraSpentMillis),
      "timeouts" -> intMap(value.timeouts),
      "away" -> ints(value.away.toVector.sorted),
      "auto" -> stringMap(value.autoActions),
      "pausedAt" -> optional(value.pausedAt)(at => ujson.Num(at.toDouble)),
      "aborted" -> value.aborted,
      "closed" -> value.closed
    )

  def readRoom(json: ujson.Value): Room =
    checkVersion(json)
    val fields = json.obj
    def added[A](name: String, fallback: A)(read: ujson.Value => A): A =
      fields.get(name).fold(fallback)(read)
    Room(
      int(json("levelSec")),
      SortedMap.from(json("seats").arr.map(e => int(e(0)) -> readPlayer(e(1)))),
      json("host").numOpt.map(_.toInt),
      json("botSeed").strOpt.map(_.toLong),
      readGameState(json("game")),
      json("handEvents").arr.map(readGameEvent).toVector,
      added("turnMs", Room.TurnMillis)(_.num.toLong),
      added("extraSpentMs", Map.empty[Int, Long])(
        _.obj.map((k, v) => k.toInt -> v.num.toLong).toMap
      ),
      added("timeouts", Map.empty[Int, Int])(readIntMap),
      added("away", Set.empty[Int])(readInts(_).toSet),
      added("auto", Map.empty[Int, String])(_.obj.map((k, v) => k.toInt -> v.str).toMap),
      added("pausedAt", Option.empty[Long])(_.numOpt.map(_.toLong)),
      added("aborted", false)(_.bool),
      added("closed", false)(_.bool)
    )

  private def checkVersion(json: ujson.Value): Unit =
    val version = int(json("v"))
    require(version >= 1 && version <= Version, s"읽을 수 없는 기록 버전 $version")

  private def playerJson(player: Player): ujson.Obj =
    ujson.Obj(
      "nickname" -> player.nickname,
      "tokenHash" -> optional(player.tokenHash)(ujson.Str(_))
    )

  private def readPlayer(json: ujson.Value): Player =
    Player(json("nickname").str, json("tokenHash").strOpt)

  private def optional[A](value: Option[A])(json: A => ujson.Value): ujson.Value =
    value.fold[ujson.Value](ujson.Null)(json)

  private def int(json: ujson.Value): Int = json.num.toInt

  private def cards(values: Vector[Card]): ujson.Arr =
    ujson.Arr.from(values.map(card => ujson.Str(card.toString)))

  private def readCards(json: ujson.Value): Vector[Card] =
    json.arr.map(card => Card.parse(card.str).get).toVector

  private def ints(values: Iterable[Int]): ujson.Arr =
    ujson.Arr.from(values.map(ujson.Num(_)))

  private def readInts(json: ujson.Value): Vector[Int] = json.arr.map(int).toVector

  private def intMap(values: Map[Int, Int]): ujson.Obj =
    val json = ujson.Obj()
    values.toVector.sortBy(_._1).foreach((key, value) => json(key.toString) = value)
    json

  private def longMap(values: Map[Int, Long]): ujson.Obj =
    val json = ujson.Obj()
    values.toVector.sortBy(_._1).foreach((key, value) => json(key.toString) = value.toDouble)
    json

  private def stringMap(values: Map[Int, String]): ujson.Obj =
    val json = ujson.Obj()
    values.toVector.sortBy(_._1).foreach((key, value) => json(key.toString) = value)
    json

  private def readIntMap(json: ujson.Value): Map[Int, Int] =
    json.obj.map((key, value) => key.toInt -> int(value)).toMap

  private def clock(value: LevelClock): ujson.Obj =
    ujson.Obj(
      "level" -> value.level,
      "durationMs" -> value.durationMillis.toDouble,
      "remainingMs" -> value.remainingMillis.toDouble
    )

  private def readClock(json: ujson.Value): LevelClock =
    LevelClock(int(json("level")), json("durationMs").num.toLong, json("remainingMs").num.toLong)

  private def positions(value: Positions): ujson.Obj =
    ujson.Obj(
      "button" -> value.button,
      "smallBlindSeat" -> value.smallBlindSeat,
      "bigBlind" -> value.bigBlind,
      "smallBlindLive" -> value.smallBlindLive
    )

  private def readPositions(json: ujson.Value): Positions =
    Positions(
      int(json("button")),
      int(json("smallBlindSeat")),
      int(json("bigBlind")),
      json("smallBlindLive").bool
    )

  def action(value: Action): ujson.Obj =
    value match
      case Action.Fold          => ujson.Obj("action" -> "fold")
      case Action.Check         => ujson.Obj("action" -> "check")
      case Action.Call          => ujson.Obj("action" -> "call")
      case Action.Bet(amount)   => ujson.Obj("action" -> "bet", "amount" -> amount)
      case Action.Raise(amount) => ujson.Obj("action" -> "raise", "amount" -> amount)

  private def readAction(json: ujson.Value): Action =
    json("action").str match
      case "fold"  => Action.Fold
      case "check" => Action.Check
      case "call"  => Action.Call
      case "bet"   => Action.Bet(int(json("amount")))
      case "raise" => Action.Raise(int(json("amount")))
      case other   => sys.error(s"모르는 action $other")

  private def gameEvent(value: Event): ujson.Obj =
    def of(kind: String, fields: (String, ujson.Value)*): ujson.Obj =
      val json = ujson.Obj("type" -> ujson.Str(kind))
      fields.foreach((name, field) => json(name) = field)
      json
    value match
      case Event.PlayersSeated(stacks, time) =>
        of("playersSeated", "stacks" -> intMap(stacks), "clock" -> clock(time))
      case Event.TimeAdvanced(time)   => of("timeAdvanced", "clock" -> clock(time))
      case Event.PlayersRanked(ranks) => of("playersRanked", "ranks" -> intMap(ranks))
      case Event.HandStarted(number, level, at, deck) =>
        of(
          "handStarted",
          "number" -> number,
          "level" -> level,
          "positions" -> positions(at),
          "deck" -> cards(deck)
        )
      case Event.BlindPosted(seat, kind, amount) =>
        of("blindPosted", "seat" -> seat, "kind" -> kind.ordinal, "amount" -> amount)
      case Event.HoleCardsDealt(seat, dealt) =>
        of("holeCardsDealt", "seat" -> seat, "cards" -> cards(dealt))
      case Event.PlayerActed(seat, act, paid) =>
        of("playerActed", "seat" -> seat, "act" -> action(act), "paid" -> paid)
      case Event.StreetDealt(street, dealt) =>
        of("streetDealt", "street" -> street.ordinal, "cards" -> cards(dealt))
      case Event.BetReturned(seat, amount) =>
        of("betReturned", "seat" -> seat, "amount" -> amount)
      case Event.AllInRevealed(hands) =>
        of(
          "allInRevealed",
          "hands" -> ujson.Arr.from(hands.map((seat, held) => ujson.Arr(seat, cards(held))))
        )
      case Event.CardsShown(seat, held) =>
        of("cardsShown", "seat" -> seat, "cards" -> cards(held))
      case Event.CardsMucked(seat)                          => of("cardsMucked", "seat" -> seat)
      case Event.PotAwarded(pot, amount, eligible, winners) =>
        of(
          "potAwarded",
          "pot" -> pot,
          "amount" -> amount,
          "eligible" -> ints(eligible),
          "winners" -> ujson.Arr.from(winners.map(w => ujson.Arr(w.seat, w.amount)))
        )
      case Event.HandEnded => of("handEnded")

  private def readGameEvent(json: ujson.Value): Event =
    def seat = int(json("seat"))
    def amount = int(json("amount"))
    json("type").str match
      case "playersSeated" =>
        Event.PlayersSeated(readIntMap(json("stacks")), readClock(json("clock")))
      case "timeAdvanced"  => Event.TimeAdvanced(readClock(json("clock")))
      case "playersRanked" => Event.PlayersRanked(readIntMap(json("ranks")))
      case "handStarted"   =>
        Event.HandStarted(
          int(json("number")),
          int(json("level")),
          readPositions(json("positions")),
          readCards(json("deck"))
        )
      case "blindPosted" =>
        Event.BlindPosted(seat, BlindKind.fromOrdinal(int(json("kind"))), amount)
      case "holeCardsDealt" => Event.HoleCardsDealt(seat, readCards(json("cards")))
      case "playerActed"    =>
        Event.PlayerActed(seat, readAction(json("act")), int(json("paid")))
      case "streetDealt" =>
        Event.StreetDealt(Street.fromOrdinal(int(json("street"))), readCards(json("cards")))
      case "betReturned"   => Event.BetReturned(seat, amount)
      case "allInRevealed" =>
        Event.AllInRevealed(
          json("hands").arr.map(h => int(h(0)) -> readCards(h(1))).toVector
        )
      case "cardsShown"  => Event.CardsShown(seat, readCards(json("cards")))
      case "cardsMucked" => Event.CardsMucked(seat)
      case "potAwarded"  =>
        Event.PotAwarded(
          int(json("pot")),
          amount,
          readInts(json("eligible")),
          json("winners").arr.map(w => Payout(int(w(0)), int(w(1)))).toVector
        )
      case "handEnded" => Event.HandEnded
      case other       => sys.error(s"모르는 게임 기록 $other")

  private def gameState(value: GameState): ujson.Obj =
    ujson.Obj(
      "stacks" -> intMap(value.stacks),
      "hand" -> optional(value.hand)(handState),
      "clock" -> optional(value.clock)(clock),
      "ranks" -> intMap(value.ranks)
    )

  private def readGameState(json: ujson.Value): GameState =
    GameState(
      readIntMap(json("stacks")),
      Option.when(!json("hand").isNull)(readHandState(json("hand"))),
      Option.when(!json("clock").isNull)(readClock(json("clock"))),
      readIntMap(json("ranks"))
    )

  private def handState(h: HandState): ujson.Obj =
    val holes = ujson.Obj()
    h.secrets.holeCards.toVector.sortBy(_._1).foreach((s, c) => holes(s.toString) = cards(c))
    ujson.Obj(
      "number" -> h.number,
      "level" -> h.level,
      "blinds" -> ujson.Arr(h.blinds.small, h.blinds.big),
      "positions" -> positions(h.positions),
      "players" -> ints(h.players),
      "startingStacks" -> intMap(h.startingStacks),
      "street" -> h.street.ordinal,
      "board" -> cards(h.board),
      "streetBets" -> intMap(h.streetBets),
      "committed" -> intMap(h.committed),
      "folded" -> ints(h.folded.toVector.sorted),
      "acted" -> ints(h.acted.toVector.sorted),
      "currentBet" -> h.currentBet,
      "fullRaiseSize" -> h.fullRaiseSize,
      "lastActor" -> h.lastActor,
      "lastAggressor" -> optional(h.lastAggressor)(ujson.Num(_)),
      "shown" -> ints(h.shown),
      "mucked" -> ints(h.mucked),
      "awarded" -> h.awarded,
      "over" -> h.over,
      "holeCards" -> holes,
      "deck" -> cards(h.secrets.deck)
    )

  private def readHandState(j: ujson.Value): HandState =
    HandState(
      int(j("number")),
      int(j("level")),
      Blinds(int(j("blinds")(0)), int(j("blinds")(1))),
      readPositions(j("positions")),
      readInts(j("players")),
      readIntMap(j("startingStacks")),
      Street.fromOrdinal(int(j("street"))),
      readCards(j("board")),
      readIntMap(j("streetBets")),
      readIntMap(j("committed")),
      readInts(j("folded")).toSet,
      readInts(j("acted")).toSet,
      int(j("currentBet")),
      int(j("fullRaiseSize")),
      int(j("lastActor")),
      j("lastAggressor").numOpt.map(_.toInt),
      readInts(j("shown")),
      readInts(j("mucked")),
      int(j("awarded")),
      j("over").bool,
      Secrets(
        j("holeCards").obj.map((s, c) => s.toInt -> readCards(c)).toMap,
        readCards(j("deck"))
      )
    )
