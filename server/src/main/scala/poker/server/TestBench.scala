package poker.server

import java.util.concurrent.{ConcurrentHashMap, LinkedBlockingQueue, TimeUnit}
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem}
import org.apache.pekko.actor.typed.scaladsl.AskPattern.*
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.model.ws.{Message, TextMessage, WebSocketRequest}
import org.apache.pekko.stream.QueueOfferResult
import org.apache.pekko.stream.scaladsl.{Keep, Sink, Source}
import org.apache.pekko.util.Timeout

import poker.engine.*
import poker.scenario.{Record, Scenario, Seating, Step}

/** 재생한 결과
  *
  * @param links
  *   사람 자리마다 화면을 여는 주소(서버 주소 뒤에 붙임)
  */
final case class Played(code: String, links: Vector[(Int, String)], record: ujson.Value)

/** 테스트 모드. 시나리오 파일을 이 서버에 넣어 재생한다. 사람의 일은 자기 서버의 WebSocket으로 보내 보통의 접속과 같은 길(메시지 해석, 토큰과 차례 확인,
  * 저장)을 지난다. 봇은 서버 안의 봇처럼 방의 결정 함수를 거쳐 저장한다. 룰은 따로 두지 않는다.
  */
final class TestBench(dice: Dice)(using system: ActorSystem[?]):
  private val stages = ConcurrentHashMap[String, Stage]()

  /** 이 서버가 듣는 포트. 바인딩한 뒤에 정해진다. */
  @volatile var port: Int = 0

  /** 방 코드의 설정. 시나리오로 만든 방만 시계가 다르다. */
  def env(code: String, base: Env): Env =
    Option(stages.get(code)).fold(base)(stage => base.copy(now = stage.now, stage = Some(stage)))

  /** 파일을 재생한다. 파일이나 재생이 잘못되면 이유를 돌려준다. 오래 걸릴 수 있고 호출한 스레드를 막는다.
    *
    * @param stopAt
    *   이 이름의 `mark`에서 멈춘다.
    */
  def run(
      rooms: ActorRef[Rooms.Command],
      text: String,
      stopAt: Option[String]
  ): Either[String, Played] =
    Scenario.parseForServer(text).flatMap { scenario =>
      val names = scenario.hands.flatMap(_.events).collect { case Step.Mark(name) => name }
      if stopAt.exists(!names.contains(_)) then Left(s"stopAt: ${stopAt.get} 라는 mark가 없습니다")
      else
        val code = dice.roomCode()
        val stage = Stage(scenario.seats.filterNot(_.connected).map(_.seat).toSet)
        stages.put(code, stage)
        val play = Playback(rooms, code, stage, scenario)
        try play.run(stopAt)
        catch case failure: PlaybackError => Left(failure.getMessage)
        finally
          play.closeAll()
          stage.finish()
    }

  private final class PlaybackError(message: String) extends RuntimeException(message)

  /** 시나리오가 연 탭 하나 */
  private final class Tab(code: String):
    private given ExecutionContext = system.executionContext

    private val inbox = LinkedBlockingQueue[Option[ujson.Value]]()
    private var marker = 0

    private val queue =
      Source
        .queue[Message](64)
        .via(
          Http().webSocketClientFlow(WebSocketRequest(s"ws://127.0.0.1:$port/ws/rooms/$code"))
        )
        .mapAsync(1) {
          case message: TextMessage => message.toStrict(5.seconds).map(m => Some(m.text))
          case _                    => Future.successful(None)
        }
        .toMat(Sink.foreach(_.foreach(t => inbox.put(Some(ujson.read(t))))))(Keep.both)
        .mapMaterializedValue { (queue, done) =>
          done.onComplete(_ => inbox.put(None))
          queue
        }
        .run()

    def send(message: ujson.Value): Unit =
      if queue.offer(TextMessage(ujson.write(message))) != QueueOfferResult.Enqueued then
        throw PlaybackError("WebSocket으로 보내지 못했습니다")

    /** 앞서 보낸 것을 서버가 모두 처리할 때까지 기다리고, 그동안 받은 거절과 오류의 이유를 돌려준다. 서버는 메시지를 차례로 처리하므로 모르는 메시지에 대한 답이 오면
      * 앞의 것은 끝난 것이다. 연결이 닫혔으면 거기까지 돌려준다.
      */
    def settle(): Vector[String] =
      marker -= 1
      queue.offer(TextMessage(ujson.write(ujson.Obj("type" -> "sync", "turn" -> marker))))
      var reasons = Vector.empty[String]
      var waiting = true
      while waiting do
        inbox.poll(10, TimeUnit.SECONDS) match
          case null          => throw PlaybackError("서버가 WebSocket으로 답하지 않습니다")
          case None          => waiting = false
          case Some(message) =>
            val kind = message("type").str
            if message.obj.get("turn").flatMap(_.numOpt).contains(marker.toDouble) then
              waiting = false
            else if kind == "rejected" || kind == "error" then reasons :+= message("reason").str
      reasons

    def close(): Unit = queue.complete()

  private final class Playback(
      rooms: ActorRef[Rooms.Command],
      code: String,
      stage: Stage,
      scenario: Scenario
  ):
    import TournamentActor.{Inspection, Msg}

    private given Timeout = Timeout(10.seconds)

    private val tokens: Map[Int, String] =
      scenario.seats.filter(_.human).map(_.seat -> dice.token()).toMap

    /** 열어 둔 탭. 자리마다 연 차례대로다. */
    private var tabs = Map.empty[Int, Vector[(String, Tab)]]

    /** 신호가 오지 않는 자리 */
    private var silent = Set.empty[Int]

    private var attempts = Vector.empty[(String, ujson.Value)]
    private var marks = Vector.empty[(String, ujson.Value)]
    private var hands = Vector.empty[ujson.Value]

    /** 자리마다 마지막으로 끝낸 차례의 핸드 번호와 차례 번호 */
    private var lastTurns = Map.empty[Int, (Int, Int)]

    /** 멈춰 있어 아직 나누지 못한 다음 핸드의 덱 */
    private var pending: Option[Vector[Card]] = None

    private def ask[A](message: ActorRef[A] => Msg): A =
      Await.result(rooms.ask[A](reply => Rooms.Deliver(code, message(reply))), 11.seconds)

    private def inspect(): Inspection = ask[Inspection](Msg.Inspect(_))

    private def script(decide: Room => Either[String, Vector[RoomEvent]]): Unit =
      ask[Either[String, Unit]](Msg.Script(decide, _)).left.foreach(m => throw PlaybackError(m))

    def closeAll(): Unit =
      tabs.values.flatten.foreach(_._2.close())
      tabs = Map.empty

    def run(stopAt: Option[String]): Either[String, Played] =
      start()
      var stopped = false
      var index = 0
      while !stopped && index < scenario.hands.size do
        val hand = scenario.hands(index)
        if index > 0 then deal(deck(hand.deck), s"hands[$index]")
        var i = 0
        while !stopped && i < hand.events.size do
          play(hand.events(i), s"hands[$index].events[$i]")
          stopped = hand.events(i) match
            case Step.Mark(name) => stopAt.contains(name)
            case _               => false
          i += 1
        index += 1

      val end = inspect()
      val record = Record.file(attempts, marks :+ (Scenario.EndMark -> state(end)), hands)
      val links = tokens.toVector.sortBy(_._1).map((seat, token) => seat -> s"/t/$code#$token")
      Right(Played(code, links, record))

    /** 적지 않은 카드는 남은 카드를 정해진 순서로 이어 붙인다. */
    private def deck(written: Vector[Card]): Vector[Card] =
      written ++ Deck.standard.filterNot(written.contains)

    private def start(): Unit =
      val players = scenario.seats.map { entry =>
        val player =
          if entry.human then Player(s"사람${entry.seat}", Some(hashToken(tokens(entry.seat))))
          else Player(s"봇${entry.seat}", None)
        RoomEvent.Seated(entry.seat, player)
      }
      val seating: Command.SeatPlayers = Command.SeatPlayers(
        scenario.seats.map(s => s.seat -> s.stack).toMap,
        scenario.level,
        scenario.levelDurationSec,
        Some(scenario.levelRemainingSec)
      )
      script { room =>
        val seated = RoomEvent.Created(scenario.levelDurationSec) +: players
        val filled = seated.foldLeft(room)(_.apply(_))
        if room.levelDurationSec > 0 then Left("방 코드가 겹쳤습니다. 다시 넣어 주세요")
        else
          Right(
            seated ++ Room.begin(
              filled,
              0L,
              seating,
              scenario.button,
              deck(scenario.hands.head.deck)
            )
          )
      }
      scenario.seats
        .filter(s => s.human && s.connected)
        .foreach(s => connect(s.seat, Scenario.MainTab))
      // 접속한 뒤에 넣는다. 먼저 넣으면 접속이 자리 비움을 푼다.
      val spent = scenario.seats.collect {
        case s if s.extraTimeSec < 60 => s.seat -> (60 - s.extraTimeSec) * 1000L
      }.toMap
      val away = scenario.seats.filter(_.away).map(_.seat).toSet
      if spent.nonEmpty || away.nonEmpty then
        script(_ => Right(Vector(RoomEvent.Preset(spent, away))))
      after()

    private def play(step: Step, where: String): Unit =
      def fail(message: String): Nothing = throw PlaybackError(s"$where: $message")
      def seated(seat: Int): Unit =
        if !scenario.seats.exists(_.seat == seat) then fail(s"${seat}번 자리가 없습니다")
      def human(seat: Int): Unit =
        seated(seat)
        if !tokens.contains(seat) then fail(s"${seat}번 자리는 봇입니다")

      step match
        case Step.Act(seat, action, tab) =>
          seated(seat)
          if pending.isDefined then fail("게임이 멈춰 있어 다음 핸드를 아직 나누지 않았습니다")
          val now = inspect().now
          val reason =
            if tokens.contains(seat) then
              send(open(seat, tab, where), now.handNumber, now.turnNumber, action, None)
            else botAct(seat, now.handNumber, now.turnNumber, action)
          reason.foreach(code => fail(s"거절됨 ($code)"))
        case attempt: Step.Attempt =>
          import attempt.*
          seated(seat)
          seated(from)
          val now = inspect().now
          val (hand, turn) =
            if attempt.lastTurn then lastTurns.getOrElse(seat, fail(s"${seat}번 자리가 끝낸 차례가 없습니다"))
            else (now.handNumber, now.turnNumber)
          val reason =
            if attempt.invalidToken then
              human(from)
              forged(hand, turn, action)
            else if tokens.contains(from) then
              send(open(from, tab, where), hand, turn, action, Option.when(from != seat)(seat))
            else if from == seat then botAct(seat, hand, turn, action)
            else fail(s"from ${from}번 자리는 봇이라 보낼 수 없습니다")
          attempts :+= id -> Record.answer(reason)
        case Step.Advance(seconds) =>
          (1 to seconds).foreach { _ =>
            stage.advance(1000)
            signal()
            after()
          }
        case Step.Mark(name)       => marks :+= name -> state(inspect())
        case Step.Disconnect(seat) =>
          human(seat)
          silent += seat
        case Step.Connect(seat, tab) =>
          human(seat)
          connect(seat, tab)
        case Step.Leave(seat) =>
          human(seat)
          message(latest(seat, where), ujson.Obj("type" -> "leave"), where)
          tabs.getOrElse(seat, Vector.empty).foreach(_._2.close())
          tabs -= seat
        case Step.Return(seat) =>
          human(seat)
          message(latest(seat, where), ujson.Obj("type" -> "return"), where)
        case Step.ServerRestart =>
          closeAll()
          Await.result(rooms.ask[Done](Rooms.Restart(code, _)), 11.seconds): Unit
      after()

    private def message(tab: Tab, json: ujson.Value, where: String): Unit =
      tab.send(json)
      tab.settle().headOption.foreach(code => throw PlaybackError(s"$where: 거절됨 ($code)"))

    private def open(seat: Int, name: String, where: String): Tab =
      tabs
        .getOrElse(seat, Vector.empty)
        .findLast(_._1 == name)
        .map(_._2)
        .getOrElse(
          throw PlaybackError(s"$where: ${seat}번 자리의 $name 탭이 접속해 있지 않습니다(connect가 필요)")
        )

    private def latest(seat: Int, where: String): Tab =
      tabs
        .get(seat)
        .flatMap(_.lastOption)
        .map(_._2)
        .getOrElse(throw PlaybackError(s"$where: ${seat}번 자리가 접속해 있지 않습니다"))

    /** 새 탭을 연다. 같은 자리의 앞 탭은 서버가 밀어낸다. 같은 이름의 앞 탭은 닫는다. */
    private def connect(seat: Int, name: String): Unit =
      silent -= seat
      val tab = Tab(code)
      tab.send(ujson.Obj("type" -> "hello", "token" -> tokens(seat)))
      tab.settle().headOption.foreach(r => throw PlaybackError(s"${seat}번 자리가 접속하지 못함 ($r)"))
      val held = tabs.getOrElse(seat, Vector.empty)
      held.filter(_._1 == name).foreach(_._2.close())
      tabs = tabs.updated(seat, held.filterNot(_._1 == name) :+ (name -> tab))

    private def actMessage(hand: Int, turn: Int, action: Action): ujson.Obj =
      val json = Codec.action(action)
      json("type") = "act"
      json("hand") = hand
      json("turn") = turn
      json

    /** 탭에서 행동을 보내고, 거절됐으면 그 이유를 돌려준다. */
    private def send(
        tab: Tab,
        hand: Int,
        turn: Int,
        action: Action,
        claimed: Option[Int]
    ): Option[String] =
      val before = progress()
      val json = actMessage(hand, turn, action)
      claimed.foreach(json("seat") = _)
      tab.send(json)
      val reason = tab.settle().headOption
      // 저장하지 못하면 서버는 아무 답도 하지 않는다.
      if reason.isEmpty && progress() == before then throw PlaybackError("행동이 저장됐는지 알 수 없습니다")
      reason

    private def progress(): (Int, Int) =
      val stored = inspect().stored
      (stored.handNumber, stored.turnNumber)

    /** 발급한 적 없는 토큰으로 접속해 행동을 보낸다. 접속이 거절되므로 그 이유가 답이다. */
    private def forged(hand: Int, turn: Int, action: Action): Option[String] =
      val tab = Tab(code)
      try
        tab.send(ujson.Obj("type" -> "hello", "token" -> dice.token()))
        tab.send(actMessage(hand, turn, action))
        val reason = tab.settle().headOption
        if reason.isEmpty then throw PlaybackError("발급하지 않은 토큰이 거절되지 않았습니다")
        reason
      finally tab.close()

    private def botAct(seat: Int, hand: Int, turn: Int, action: Action): Option[String] =
      ask[Either[String, Unit]](
        Msg.Script(room => Room.act(room, seat, hand, turn, action).left.map(_.code), _)
      ).left.toOption

    /** 끊기지 않은 자리의 가장 최근 탭이 신호를 보낸다. */
    private def signal(): Unit =
      tabs.filterNot((seat, _) => silent(seat)).values.flatMap(_.lastOption).foreach { (_, tab) =>
        tab.send(ujson.Obj("type" -> "pong"))
        tab.settle(): Unit
      }

    private def deal(next: Vector[Card], where: String): Unit =
      val room = inspect().stored
      if pending.isDefined then throw PlaybackError(s"$where: 게임이 멈춰 있어 앞 핸드를 아직 나누지 못했습니다")
      if room.game.finished || room.aborted then throw PlaybackError(s"$where: 게임이 이미 끝났습니다")
      if !room.game.hand.exists(_.over) then throw PlaybackError(s"$where: 앞 핸드가 끝나지 않았습니다")
      pending = Some(next)
      after()

    /** 일이 하나 일어난 뒤: 서버가 스스로 할 일(자리 비움의 행동, 시간 초과, 끊김, 멈춤, 중단)을 더 없을 때까지 시키고, 멈춰서 미룬 핸드를 나누고, 끝난 핸드를
      * 기록한다.
      */
    private def after(): Unit =
      var seen = inspect()
      var changed = true
      var tries = 0
      while changed && tries < 100 do
        rooms ! Rooms.Deliver(code, Msg.Tick)
        val next = inspect()
        changed = next.stored != seen.stored
        seen = next
        tries += 1
      record(seen.stored)
      if seen.stored.betweenHands then
        pending.foreach { next =>
          pending = None
          script(room => Right(Room.nextHand(room, next)))
          after()
        }

    /** 끝난 핸드와 자리마다 마지막으로 끝낸 차례를 적는다. */
    private def record(room: Room): Unit =
      var turn = 0
      room.handEvents.foreach {
        case Event.PlayerActed(seat, _, _) =>
          turn += 1
          lastTurns = lastTurns.updated(seat, (room.handNumber, turn))
        case _ => ()
      }
      if room.game.hand.exists(_.over) && hands.size < room.handNumber then
        hands :+= Record.hand(room.game, room.handEvents)

    private def state(seen: Inspection): ujson.Value =
      val room = seen.now
      val ended = room.game.finished || room.aborted
      val status =
        if room.aborted then "aborted"
        else if room.game.finished then "finished"
        else if room.pausedAt.isDefined then "paused"
        else "running"
      val toAct = Betting.toAct(room.game).filterNot(_ => ended)
      Record.state(
        room.game,
        Seating(
          status,
          toAct,
          toAct.filter(tokens.contains).map(_ => (room.turnRemainingMillis / 1000).toInt),
          scenario.seats.map(s => s.seat -> (room.extraMillis(s.seat) / 1000).toInt),
          room.away,
          seen.connected,
          Option.when(!room.aborted)(room.game.ranks)
        )
      )
