package poker.server

import scala.concurrent.Await
import scala.concurrent.duration.*
import scala.util.Random

import org.apache.pekko.actor.testkit.typed.scaladsl.ActorTestKit
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem}
import org.apache.pekko.persistence.testkit.scaladsl.PersistenceTestKit

import poker.engine.*

class PersistenceSuite extends munit.FunSuite:
  import TournamentActor.Msg

  private var now = 0L
  private val handLog = MemoryHandLog()
  private val env =
    Env(Dice(), handLog, handPauseMillis = 0, botDelayMillis = (0, 0), now = () => now)
  private val kit = ActorTestKit("persistence-test", TestConfig.memory)
  private val store = PersistenceTestKit(kit.system)

  override def afterAll(): Unit = kit.shutdownTestKit()

  private def ask[A](room: ActorRef[Msg])(message: ActorRef[A] => Msg): A =
    val probe = kit.createTestProbe[A]()
    room ! message(probe.ref)
    probe.receiveMessage(5.seconds)

  private def state(room: ActorRef[Msg]): Room =
    ask[Either[RoomError, Room]](room)(Msg.Get(_)).toOption.get

  private def twoHumans(code: String): (ActorRef[Msg], Map[Int, String]) =
    val room = kit.spawn(TournamentActor(code, env))
    val host = ask[Either[RoomError, Ticket]](room)(Msg.Create(1, "가", false, _)).toOption.get
    val guest = ask[Either[RoomError, Ticket]](room)(Msg.Join("나", _)).toOption.get
    ask[Either[RoomError, Unit]](room)(Msg.Lobby(host.token, LobbyCommand.Start, _))
    (room, Map(host.seat -> host.token, guest.seat -> guest.token))

  /** 차례인 사람이 할 수 있는 행동 가운데 하나 */
  private def choose(room: Room, random: Random): (Int, Action) =
    val seat = Betting.toAct(room.game).get
    val legal = Betting.legalActions(room.game, seat).get
    val options = Vector(
      Option.when(legal.fold)(Action.Fold),
      Option.when(legal.check)(Action.Check),
      legal.callTo.map(_ => Action.Call),
      legal.bet.map(r => Action.Bet(r.min)),
      legal.raiseTo.map(r => Action.Raise(if random.nextInt(5) == 0 then r.max else r.min))
    ).flatten
    (seat, options(random.nextInt(options.size)))

  private def act(
      room: ActorRef[Msg],
      token: String,
      hand: Int,
      turn: Int,
      action: Action
  ): Either[RoomError, Unit] =
    ask[Either[RoomError, Unit]](room)(Msg.Act(token, hand, turn, action, _))

  test("같은 차례의 두 번째 행동과 남의 차례의 행동은 거절한다"):
    val (room, tokens) = twoHumans("TURNAA")
    val before = state(room)
    val seat = Betting.toAct(before.game).get
    val other = tokens.keys.find(_ != seat).get
    val (hand, turn) = (before.handNumber, before.turnNumber)
    assertEquals(act(room, "0" * 32, hand, turn, Action.Call), Left(RoomError.InvalidToken))
    assertEquals(act(room, tokens(other), hand, turn, Action.Call), Left(RoomError.NotYourTurn))
    assertEquals(
      act(room, tokens(seat), hand, turn, Action.Raise(51)),
      Left(RoomError.BelowMinimum)
    )
    assertEquals(act(room, tokens(seat), hand, turn, Action.Call), Right(()))
    assertEquals(act(room, tokens(seat), hand, turn, Action.Call), Left(RoomError.TooLate))

  test("저장이 실패하면 거절이라고 답하지 않고 저장된 기록으로 되살린다"):
    val (room, tokens) = twoHumans("FAILAA")
    val before = state(room)
    val seat = Betting.toAct(before.game).get
    store.failNextPersisted("tournament|FAILAA")
    val probe = kit.createTestProbe[Either[RoomError, Unit]]()
    room ! Msg.Act(tokens(seat), before.handNumber, before.turnNumber, Action.Call, probe.ref)
    probe.expectNoMessage(1.second)
    assertEquals(state(room), before)
    assertEquals(
      act(room, tokens(seat), before.handNumber, before.turnNumber, Action.Call),
      Right(())
    )

  test("핸드 중간에 액터를 다시 켜면 같은 상태이고 끝난 핸드는 표에 한 번만 남는다"):
    val random = Random(7)
    val (first, tokens) = twoHumans("REPLAY")
    var room = first
    var restarts = 0
    var current = state(room)
    while !current.game.finished && restarts < 30 do
      now += 1000
      val (seat, action) = choose(current, random)
      assertEquals(
        act(room, tokens(seat), current.handNumber, current.turnNumber, action),
        Right(())
      )
      // 다음 핸드는 잠깐 뒤에 시작한다.
      current = eventually(state(room))(r => !r.betweenHands)
      if random.nextInt(3) == 0 then
        kit.stop(room)
        room = kit.spawn(TournamentActor("REPLAY", env))
        restarts += 1
        // 되살린 판은 접속한 사람이 없어 멈춘다(ON11). 그 밖에는 같다.
        val restored = state(room)
        assert(restored.pausedAt.isDefined || current.game.finished)
        assertEquals(restored.copy(pausedAt = None), current.copy(pausedAt = None))
    assert(restarts > 3, restarts)
    val finished = current.handNumber - (if current.game.finished then 0 else 1)
    val hands = Await.result(handLog.hands("REPLAY"), 5.seconds)
    assertEquals(hands.map(_("hand").num.toInt).toList, (1 to finished).toList)
    for hand <- hands do
      assertEquals(
        hand("startingStacks").obj.values.map(_.num).sum,
        hand("stacks").obj.values.map(_.num).sum
      )

  test("저장 형식은 버전이 있는 JSON이고 읽으면 같은 값이다"):
    given ActorSystem[?] = kit.system
    val (room, tokens) = twoHumans("CODECA")
    val random = Random(1)
    var current = state(room)
    var rebuilt = Room.empty
    for _ <- 1 to 40 if !current.game.finished do
      assertEquals(Codec.readRoom(ujson.read(ujson.write(Codec.room(current)))), current)
      val (seat, action) = choose(current, random)
      act(room, tokens(seat), current.handNumber, current.turnNumber, action)
      current = eventually(state(room))(r => !r.betweenHands)
    val stored = store.persistedInStorage("tournament|CODECA").map(_.asInstanceOf[RoomEvent])
    for event <- stored do
      val json = ujson.read(ujson.write(Codec.event(event)))
      assertEquals(json("v").num, Codec.Version.toDouble)
      assertEquals(Codec.readEvent(json), event)
      rebuilt = rebuilt.apply(event)
    assertEquals(rebuilt, current)

  private def eventually(read: => Room)(done: Room => Boolean): Room =
    var value = read
    var tries = 0
    while !done(value) && tries < 200 do
      Thread.sleep(10)
      value = read
      tries += 1
    assert(done(value), "시간 안에 다음 핸드가 시작되지 않았습니다")
    value
