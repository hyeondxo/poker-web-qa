package poker.server

import scala.concurrent.duration.*

import org.apache.pekko.actor.testkit.typed.scaladsl.ActorTestKit
import org.apache.pekko.actor.typed.ActorRef

import poker.engine.*

class BotSuite extends munit.FunSuite:
  import TournamentActor.Msg

  override val munitTimeout: Duration = 2.minutes

  /** 네 자리 모두를 봇의 규칙으로 움직여 토너먼트를 끝까지 진행한다. */
  private def play(seed: Long): (Room, Int) =
    val dice = Dice()
    def run(room: Room, events: Room.Decision): Room =
      events.fold(e => fail(e.code), _.foldLeft(room)(_.apply(_)))
    var room = run(Room.empty, Room.create(Room.empty, 3))
    room = run(room, Room.join(room, "가", "hash"))
    for _ <- 1 to 3 do room = run(room, Room.addBot(room, 1))
    room = run(room, Room.start(room, 1, seed, 1, dice.deck()))
    var actions = 0
    var bustPauses = 0
    while !room.game.finished && actions < 20000 do
      if room.betweenHands then
        // 사람(1번)이 카드를 받은 핸드는 그 핸드에서 탈락해도 볼 시간을 둔다. 그 뒤의 핸드는 두지 않는다.
        assertEquals(room.humanDealt, room.game.hand.get.players.contains(1))
        if room.humanDealt && room.game.ranks.contains(1) then bustPauses += 1
        room = Room.nextHand(room, dice.deck()).foldLeft(room)(_.apply(_))
      else
        val seat = Betting.toAct(room.game).get
        val random = Bot.random(seed, room.handNumber, room.turnNumber, seat)
        val action = Bot.decide(SeatView.of("TEST22", room, seat, 0), random)
        room = run(room, Room.act(room, seat, room.handNumber, room.turnNumber, action))
        actions += 1
      assertEquals(room.game.totalChips, 4 * Room.StartingStack)
    assert(bustPauses <= 1, bustPauses)
    (room, actions)

  test("봇의 행동은 거절되지 않고, 블라인드가 오르지 않아도 토너먼트가 끝난다"):
    for seed <- 1L to 20L do
      val (room, actions) = play(seed)
      assert(room.game.finished, s"seed $seed: $actions 번 행동, ${room.handNumber} 핸드")
      assertEquals(room.game.ranks.size, 4)

  test("같은 상태와 시드에서는 같은 행동을 고른다"):
    val room = play(3)._1
    assert(room.game.finished)
    val a = Bot.random(9, 2, 3, 4)
    val b = Bot.random(9, 2, 3, 4)
    assertEquals(a.nextLong(), b.nextLong())

  test("사람이 탈락하면 봇끼리 끝까지 진행한다"):
    // 사람이 탈락한 뒤에는 시계를 읽을 때마다 5초가 흐른 것으로 해 블라인드가 오르게 한다. 그대로 두면 덱에 따라 수백 핸드가 걸린다.
    // 탈락하기 전에 흐르게 하면, 접속한 화면이 없는 이 테스트에서는 판이 멈춘다(ON11).
    val time = java.util.concurrent.atomic.AtomicLong()
    val busted = java.util.concurrent.atomic.AtomicBoolean()
    val env = Env(
      Dice(),
      MemoryHandLog(),
      handPauseMillis = 0,
      botDelayMillis = (0, 0),
      now = () => time.addAndGet(if busted.get() then 5000 else 0)
    )
    val kit = ActorTestKit("bot-test", TestConfig.memory)
    try
      val room = kit.spawn(TournamentActor("BOTS22", env))
      def ask[A](message: ActorRef[A] => Msg): A =
        val probe = kit.createTestProbe[A]()
        room ! message(probe.ref)
        probe.receiveMessage(5.seconds)
      val host =
        ask[Either[RoomError, Ticket]](Msg.Create(1, "가", true, _)).toOption.get
      var state = ask[Either[RoomError, Room]](Msg.Get(_)).toOption.get
      val deadline = 60.seconds.fromNow
      // 사람은 차례마다 가진 칩을 모두 넣어 곧 탈락하거나 이긴다.
      while !state.game.finished && deadline.hasTimeLeft() do
        if Betting.toAct(state.game).contains(host.seat) then
          val legal = Betting.legalActions(state.game, host.seat).get
          val action = legal.raiseTo
            .map(r => Action.Raise(r.max))
            .orElse(legal.bet.map(r => Action.Bet(r.max)))
            .orElse(legal.callTo.map(_ => Action.Call))
            .getOrElse(Action.Check)
          ask[Either[RoomError, Unit]](
            Msg.Act(host.token, state.handNumber, state.turnNumber, action, _)
          )
        else Thread.sleep(10)
        state = ask[Either[RoomError, Room]](Msg.Get(_)).toOption.get
        busted.set(state.game.ranks.contains(host.seat))
      assert(state.game.finished, s"${state.handNumber} 핸드에서 끝나지 않음")
    finally kit.shutdownTestKit()
