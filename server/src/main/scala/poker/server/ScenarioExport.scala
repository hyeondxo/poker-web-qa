package poker.server

import poker.engine.*

/** 저장한 이벤트로 시나리오 파일(docs/scenario-format.md)을 만든다. 첫 핸드부터 담는다. 둘째 핸드부터의 버튼과 블라인드 자리는 앞 핸드에서 정해지고,
  * 형식은 중간 핸드의 죽은 버튼이나 죽은 스몰 블라인드를 적지 못한다.
  *
  * 파일에는 덱(모든 손패와 보드)이 들어 있다. 끝나지 않은 판의 파일은 밖에 보이면 안 된다.
  */
object ScenarioExport:

  private final case class Hand(
      number: Int,
      deck: Vector[Card],
      dealt: Int,
      events: Vector[ujson.Value]
  )

  private final case class Progress(
      room: Room = Room.empty,
      start: Option[(Map[Int, Int], LevelClock)] = None,
      button: Int = 0,
      clock: Option[LevelClock] = None,
      passedMillis: Long = 0,
      advancedSec: Long = 0,
      hands: Vector[Hand] = Vector.empty,
      over: Set[Int] = Set.empty
  )

  /** @param lastHand
    *   마지막으로 담을 핸드의 번호. 없으면 끝난 핸드까지다. 진행 중인 핸드는 번호를 적어야 담는다.
    */
  def of(code: String, events: Seq[RoomEvent], lastHand: Option[Int]): Either[String, ujson.Obj] =
    val done = events.foldLeft(Progress())(step)
    val finished = done.over.maxOption.getOrElse(0)
    val last = lastHand.getOrElse(finished)
    if done.start.isEmpty then Left(s"$code: 시작한 게임의 기록이 없습니다")
    else if lastHand.isEmpty && finished == 0 then Left(s"$code: 끝난 핸드가 없습니다")
    else if !done.hands.exists(_.number == last) then Left(s"$code: ${last}번 핸드가 없습니다")
    else Right(file(code, done, done.hands.filter(_.number <= last)))

  private def step(p: Progress, event: RoomEvent): Progress =
    val room = p.room.apply(event)
    val next = p.copy(room = room)
    event match
      case RoomEvent.Game(happened) =>
        happened match
          case Event.PlayersSeated(stacks, clock) =>
            next.copy(start = Some(stacks -> clock), clock = Some(clock))
          case Event.TimeAdvanced(clock) =>
            next.copy(
              clock = Some(clock),
              passedMillis = p.passedMillis + p.clock.fold(0L)(passed(_, clock))
            )
          case Event.HandStarted(number, _, positions, deck) =>
            // 지난 핸드 뒤에 흐른 시간은 그 핸드의 끝에 적는다. 초 아래를 버려도 레벨이 바뀌는 때는 같다.
            val seconds = p.passedMillis / 1000 - p.advancedSec
            val before =
              if seconds <= 0 || p.hands.isEmpty then p.hands
              else
                p.hands.init :+ p.hands.last.copy(events =
                  p.hands.last.events :+ ujson.Obj(
                    "type" -> "advance",
                    "seconds" -> seconds.toDouble
                  )
                )
            next.copy(
              button = if p.hands.isEmpty then positions.button else p.button,
              advancedSec = p.passedMillis / 1000,
              hands = before :+ Hand(number, deck, 0, Vector.empty)
            )
          case Event.HoleCardsDealt(_, _) =>
            next.copy(hands = last(p.hands)(h => h.copy(dealt = h.dealt + 1)))
          case Event.PlayerActed(seat, act, _) =>
            val json = Codec.action(act)
            json("type") = "action"
            json("seat") = seat
            next.copy(hands = last(p.hands)(h => h.copy(events = h.events :+ json)))
          case Event.HandEnded => next.copy(over = p.over ++ p.hands.lastOption.map(_.number))
          case _               => next
      case _ => next

  private def last(hands: Vector[Hand])(change: Hand => Hand): Vector[Hand] =
    hands.init :+ change(hands.last)

  /** 두 시계 사이에 흐른 시간. 마지막 레벨은 시간이 다 되면 처음부터 다시 센다. */
  private def passed(from: LevelClock, to: LevelClock): Long =
    val millis =
      (to.level - from.level) * from.durationMillis + from.remainingMillis - to.remainingMillis
    if millis < 0 then millis + from.durationMillis else millis

  private def file(code: String, p: Progress, hands: Vector[Hand]): ujson.Obj =
    val (stacks, clock) = p.start.get
    ujson.Obj(
      "formatVersion" -> 1,
      "name" -> s"export-$code-hands-1-${hands.last.number}",
      "seats" -> ujson.Arr.from(stacks.toVector.sortBy(_._1).map { (seat, stack) =>
        val entry = ujson.Obj("seat" -> seat, "stack" -> stack)
        if p.room.seats.get(seat).exists(_.bot) then entry("kind") = "bot"
        entry
      }),
      "button" -> p.button,
      "level" -> clock.level,
      "levelDurationSec" -> (clock.durationMillis / 1000).toDouble,
      "levelRemainingSec" -> (clock.remainingMillis / 1000).toDouble,
      "hands" -> ujson.Arr.from(hands.map { hand =>
        // 손패 2장씩과 보드 5장이면 된다. 나머지 카드는 결과에 닿지 않는다.
        ujson.Obj(
          "deck" -> ujson.Arr.from(
            hand.deck.take(hand.dealt * 2 + 5).map(c => ujson.Str(c.toString))
          ),
          "events" -> ujson.Arr.from(hand.events)
        )
      })
    )
