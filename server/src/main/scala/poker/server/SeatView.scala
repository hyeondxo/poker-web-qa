package poker.server

import poker.engine.*

/** 한 자리에서 보이는 상태. 밖으로 나가는 게임 정보는 모두 여기를 거친다(화면과 봇이 같이 씀).
  *
  * 담지 않는 것: 덱, 공개하지 않은 남의 손패, 버린 패, 토큰과 토큰의 해시. 남의 손패는 엔진이 공개한 자리(`shown`)의 것만 담는다.
  */
object SeatView:

  /** @param viewer
    *   보는 자리
    * @param elapsedMillis
    *   마지막으로 저장한 뒤 흐른 시간. 남은 레벨 시간과 차례의 시간을 보여 줄 때만 쓴다.
    * @param connected
    *   접속해 있는 사람의 자리. 저장하지 않는 값이라 밖에서 받는다.
    */
  def of(
      code: String,
      room: Room,
      viewer: Int,
      elapsedMillis: Long,
      connected: Set[Int] = Set.empty
  ): ujson.Obj =
    val elapsed = if room.running then elapsedMillis else 0L
    val view = ujson.Obj(
      "type" -> "state",
      "code" -> code,
      "you" -> viewer,
      "started" -> room.started,
      "finished" -> room.game.finished,
      "paused" -> room.pausedAt.isDefined,
      "aborted" -> room.aborted,
      "host" -> optional(room.host)(ujson.Num(_)),
      "levelMinutes" -> room.levelDurationSec / 60,
      "seats" -> ujson.Arr.from(
        room.seats.map((seat, player) => seatView(room, seat, player, viewer, elapsed, connected))
      ),
      // 중단되면 순위를 매기지 않는다(ON11).
      "ranks" -> intMap(if room.aborted then Map.empty else room.game.ranks),
      "level" -> optional(room.game.clock)(levelView(_, elapsed, room.game.finished)),
      "hand" -> optional(room.game.hand)(handView(room, _, viewer, elapsed))
    )
    view

  private def seatView(
      room: Room,
      seat: Int,
      player: Player,
      viewer: Int,
      elapsed: Long,
      connected: Set[Int]
  ): ujson.Obj =
    val hand = room.game.hand
    val inHand = hand.exists(_.players.contains(seat))
    val cards = hand.flatMap { h =>
      h.secrets.holeCards.get(seat).filter(_ => seat == viewer || h.shown.contains(seat))
    }
    ujson.Obj(
      "seat" -> seat,
      "nickname" -> player.nickname,
      "bot" -> player.bot,
      "stack" -> optional(room.game.stacks.get(seat))(ujson.Num(_)),
      "bet" -> hand.filterNot(_.over).fold(0)(_.streetBet(seat)),
      "inHand" -> inHand,
      "folded" -> hand.exists(_.folded(seat)),
      "cards" -> optional(cards)(cardList),
      "away" -> room.away(seat),
      // 신호가 오는지(ON05). 봇은 `null`이다.
      "connected" -> optional(Option.when(!player.bot)(connected(seat)))(ujson.Bool(_)),
      // 남은 추가 시간. 봇은 `null`이다.
      "extraMs" -> optional(Option.when(!player.bot)(extraLeft(room, seat, elapsed)))(ms =>
        ujson.Num(ms.toDouble)
      )
    )

  private def extraLeft(room: Room, seat: Int, elapsed: Long): Long =
    val over =
      if room.humanToAct.contains(seat) then (elapsed - room.turnRemainingMillis).max(0) else 0
    (room.extraMillis(seat) - over).max(0)

  private def levelView(clock: LevelClock, elapsed: Long, finished: Boolean): ujson.Obj =
    val remaining =
      if finished then clock.remainingMillis else (clock.remainingMillis - elapsed).max(0)
    val blinds = Blinds.ofLevel(clock.level)
    val next = Option.when(clock.level < Blinds.levels.size)(Blinds.ofLevel(clock.level + 1))
    ujson.Obj(
      "number" -> clock.level,
      "remainingMs" -> remaining.toDouble,
      "smallBlind" -> blinds.small,
      "bigBlind" -> blinds.big,
      "next" -> optional(next)(b => ujson.Obj("smallBlind" -> b.small, "bigBlind" -> b.big))
    )

  private def handView(room: Room, hand: HandState, viewer: Int, elapsed: Long): ujson.Obj =
    val game = room.game
    val committed = hand.committed.values.sum
    val toAct = Betting.toAct(game)
    // 올인이 있을 때만 사이드팟을 나눠 보여 준다. 나누는 계산은 엔진의 것을 쓴다.
    val allIn = hand.contenders.filter(game.stacks(_) == 0).toSet
    val pots =
      if hand.over || allIn.isEmpty then Vector.empty
      else Pots.inProgress(hand.committed, hand.folded, allIn)
    ujson.Obj(
      "number" -> hand.number,
      "turn" -> room.turnNumber,
      "level" -> hand.level,
      "smallBlind" -> hand.blinds.small,
      "bigBlind" -> hand.blinds.big,
      "button" -> hand.positions.button,
      "smallBlindSeat" -> optional(hand.positions.smallBlind)(ujson.Num(_)),
      "bigBlindSeat" -> hand.positions.bigBlind,
      "street" -> hand.street.toString.toLowerCase(java.util.Locale.ROOT),
      "board" -> cardList(hand.board),
      "pot" -> (if hand.over then 0 else committed - hand.awarded),
      "pots" -> ujson.Arr.from(
        pots.map(p => ujson.Obj("amount" -> p.amount, "eligible" -> ints(p.eligible)))
      ),
      "toAct" -> optional(toAct)(ujson.Num(_)),
      // 차례가 아직 오지 않은 자리가 콜하려면 더 내야 하는 금액. 미리 고르기에 쓴다. 차례이거나 더 행동할 수 없으면 `null`이다.
      "toCall" -> optional(
        Option.when(
          !hand.over && hand.contenders.contains(viewer) && game.stacks(viewer) > 0 &&
            !toAct.contains(viewer)
        )(Betting.toCall(game, viewer))
      )(ujson.Num(_)),
      // 차례인 사람의 30초 가운데 남은 시간. 봇의 차례와 차례가 없을 때는 `null`이다.
      "turnRemainingMs" -> optional(room.humanToAct)(_ =>
        ujson.Num((room.turnRemainingMillis - elapsed).max(0).toDouble)
      ),
      "over" -> hand.over,
      // 할 수 있는 행동은 차례인 사람에게만 준다.
      "legal" -> optional(Betting.legalActions(game, viewer))(legal),
      "replay" -> optional(Option.when(hand.over)(room.handEvents.filter(isPublic)))(replay),
      "events" -> events(room)
    )

  /** 행동에는 서버가 대신한 것이면 그 이유(`auto`)를 붙인다. */
  private def events(room: Room): ujson.Arr =
    var turn = 0
    ujson.Arr.from(
      HandRecord.roundTotals(room.handEvents).flatMap { (event, total) =>
        val json = publicEvent(event, total)
        if event.isInstanceOf[Event.PlayerActed] then
          turn += 1
          json.foreach(_("auto") = optional(room.autoActions.get(turn))(ujson.Str(_)))
        json
      }
    )

  private def replay(shown: Vector[Event]): ujson.Obj =
    ujson.Obj("stepMs" -> Replay.StepMillis, "cuts" -> ints(Replay.cuts(shown)))

  private def legal(value: LegalActions): ujson.Obj =
    def range(amounts: Option[AmountRange]): ujson.Value =
      optional(amounts)(r => ujson.Obj("min" -> r.min, "max" -> r.max))
    ujson.Obj(
      "fold" -> value.fold,
      "check" -> value.check,
      "callTo" -> optional(value.callTo)(ujson.Num(_)),
      "bet" -> range(value.bet),
      "raiseTo" -> range(value.raiseTo)
    )

  /** `events`에 담는 사건인지. 덱(`HandStarted`)과 손패(`HoleCardsDealt`)는 아니다. */
  def isPublic(event: Event): Boolean = publicEvent(event, 0).isDefined

  /** 핸드에서 일어난 일 가운데 모두가 볼 수 있는 것. 덱(`HandStarted`)과 손패(`HoleCardsDealt`)는 버린다. */
  private def publicEvent(event: Event, total: Int): Option[ujson.Obj] =
    def of(kind: String, fields: (String, ujson.Value)*) =
      val json = ujson.Obj("type" -> ujson.Str(kind))
      fields.foreach((name, value) => json(name) = value)
      Some(json)
    event match
      case Event.BlindPosted(seat, kind, amount) =>
        of(
          "blind",
          "seat" -> seat,
          "blind" -> kind.toString.toLowerCase(java.util.Locale.ROOT),
          "amount" -> amount
        )
      case Event.PlayerActed(seat, action, paid) =>
        val json = Codec.action(action)
        json("type") = "action"
        json("seat") = seat
        json("amount") = total
        json("paid") = paid
        Some(json)
      case Event.StreetDealt(street, cards) =>
        of(
          "street",
          "street" -> street.toString.toLowerCase(java.util.Locale.ROOT),
          "cards" -> cardList(cards)
        )
      case Event.BetReturned(seat, amount) => of("refund", "seat" -> seat, "amount" -> amount)
      case Event.AllInRevealed(hands)      =>
        of(
          "reveal",
          "hands" -> ujson.Arr.from(
            hands.map((seat, held) => ujson.Obj("seat" -> seat, "cards" -> cardList(held)))
          )
        )
      case Event.CardsShown(seat, held) => of("show", "seat" -> seat, "cards" -> cardList(held))
      case Event.CardsMucked(seat)      => of("muck", "seat" -> seat)
      case Event.PotAwarded(pot, amount, _, winners) =>
        of(
          "award",
          "pot" -> pot,
          "amount" -> amount,
          "winners" -> ujson.Arr.from(
            winners.map(w => ujson.Obj("seat" -> w.seat, "amount" -> w.amount))
          )
        )
      case Event.HandEnded => of("end")
      case _: Event.HandStarted | _: Event.HoleCardsDealt | _: Event.PlayersSeated |
          _: Event.TimeAdvanced | _: Event.PlayersRanked =>
        None

  private def cardList(cards: Vector[Card]): ujson.Arr =
    ujson.Arr.from(cards.map(card => ujson.Str(card.toString)))

  private def ints(values: Iterable[Int]): ujson.Arr = ujson.Arr.from(values.map(ujson.Num(_)))

  private def intMap(values: Map[Int, Int]): ujson.Obj =
    val json = ujson.Obj()
    values.toVector.sortBy(_._1).foreach((k, v) => json(k.toString) = v)
    json

  private def optional[A](value: Option[A])(json: A => ujson.Value): ujson.Value =
    value.fold[ujson.Value](ujson.Null)(json)
