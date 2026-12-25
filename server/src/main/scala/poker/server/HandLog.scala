package poker.server

import scala.concurrent.{ExecutionContext, Future}

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.connectors.cassandra.CassandraSessionSettings
import org.apache.pekko.stream.connectors.cassandra.scaladsl.CassandraSessionRegistry

import poker.engine.*

/** 끝난 핸드 한 줄 */
final case class HandSummary(
    hand: Int,
    level: Int,
    button: Int,
    smallBlind: Option[Int],
    bigBlind: Int,
    board: Vector[String],
    startingStacks: Map[Int, Int],
    stacks: Map[Int, Int],
    bots: Vector[Int],
    winners: Map[Int, Int],
    refunds: Map[Int, Int]
)

/** 행동 한 줄. `amount`는 그 라운드에 낸 총액이다. */
final case class HandAction(
    seq: Int,
    seat: Int,
    bot: Boolean,
    street: String,
    action: String,
    amount: Int,
    paid: Int,
    auto: Option[String] = None
)

final case class HandRecord(summary: HandSummary, actions: Vector[HandAction])

object HandLog:
  /** 핸드 하나를 쓰는 차례. 행동을 하나씩 모두 쓴 뒤에 요약을 쓴다. 요약이 있으면 행동이 다 있다는 뜻이라, 조회는 요약이 없는 핸드를 보여 주지 않는다. */
  def inOrder(actions: Vector[() => Future[Done]], summary: () => Future[Done])(using
      ExecutionContext
  ): Future[Done] =
    actions
      .foldLeft(Future.successful[Done](Done))((done, next) => done.flatMap(_ => next()))
      .flatMap(_ => summary())

object HandRecord:
  /** 마지막으로 끝난 핸드의 기록. 진행 중이거나 핸드가 없으면 `None`이다. 덱과 손패는 담지 않는다. */
  def of(room: Room): Option[HandRecord] =
    room.game.hand.filter(_.over).map { hand =>
      val bots = room.seats.collect { case (seat, player) if player.bot => seat }.toSet
      var street = Street.Preflop
      var winners = Map.empty[Int, Int]
      var refunds = Map.empty[Int, Int]
      var actions = Vector.empty[HandAction]
      roundTotals(room.handEvents).foreach {
        case (Event.StreetDealt(next, _), _)             => street = next
        case (Event.PlayerActed(seat, act, paid), total) =>
          actions :+= HandAction(
            actions.size + 1,
            seat,
            bots(seat),
            street.toString.toLowerCase(java.util.Locale.ROOT),
            Codec.action(act)("action").str,
            total,
            paid,
            room.autoActions.get(actions.size + 1)
          )
        case (Event.BetReturned(seat, amount), _) =>
          refunds = refunds.updated(seat, refunds.getOrElse(seat, 0) + amount)
        case (Event.PotAwarded(_, _, _, paid), _) =>
          paid.foreach(w =>
            winners = winners.updated(w.seat, winners.getOrElse(w.seat, 0) + w.amount)
          )
        case _ => ()
      }
      HandRecord(
        HandSummary(
          hand.number,
          hand.level,
          hand.positions.button,
          hand.positions.smallBlind,
          hand.positions.bigBlind,
          hand.board.map(_.toString),
          hand.startingStacks,
          room.game.stacks,
          bots.toVector.sorted,
          winners,
          refunds
        ),
        actions
      )
    }

  /** 사건마다 그 자리가 이번 라운드에 낸 총액을 붙인다. 블라인드와 행동이 아니면 0이다. 행동 뒤의 총액이라 폴드와 체크에도 값이 있다. */
  def roundTotals(events: Vector[Event]): Vector[(Event, Int)] =
    var bets = Map.empty[Int, Int]
    events.map { event =>
      val total = event match
        case Event.BlindPosted(seat, _, amount) =>
          bets = bets.updated(seat, amount)
          amount
        case Event.PlayerActed(seat, _, paid) =>
          bets = bets.updated(seat, bets.getOrElse(seat, 0) + paid)
          bets(seat)
        case _: Event.StreetDealt =>
          bets = Map.empty
          0
        case _ => 0
      event -> total
    }

  def summaryJson(s: HandSummary): ujson.Obj =
    def seats(values: Map[Int, Int]) =
      val json = ujson.Obj()
      values.toVector.sortBy(_._1).foreach((k, v) => json(k.toString) = v)
      json
    ujson.Obj(
      "hand" -> s.hand,
      "level" -> s.level,
      "button" -> s.button,
      "smallBlind" -> s.smallBlind.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
      "bigBlind" -> s.bigBlind,
      "board" -> ujson.Arr.from(s.board.map(ujson.Str(_))),
      "startingStacks" -> seats(s.startingStacks),
      "stacks" -> seats(s.stacks),
      "bots" -> ujson.Arr.from(s.bots.map(ujson.Num(_))),
      "winners" -> seats(s.winners),
      "refunds" -> seats(s.refunds)
    )

  def actionJson(a: HandAction): ujson.Obj =
    ujson.Obj(
      "seq" -> a.seq,
      "seat" -> a.seat,
      "bot" -> a.bot,
      "street" -> a.street,
      "action" -> a.action,
      "amount" -> a.amount,
      "paid" -> a.paid,
      "auto" -> a.auto.fold[ujson.Value](ujson.Null)(ujson.Str(_))
    )

/** 분석용 표. 같은 핸드를 두 번 써도 결과가 같다. `write`가 실패하면 그 핸드는 덜 쓰인 것이고 다시 쓰면 된다. 서버는 [[RetryingHandLog]]로 감싸
  * 쓴다.
  */
trait HandLog:
  def write(code: String, record: HandRecord): Future[Done]

  /** 1번부터 `finished`번까지의 끝난 핸드 가운데 없는 것을 저장된 이벤트에서 다시 만들어 채운다. 곧바로 돌아온다. 스스로 못 채우는 저장소는 아무것도 하지
    * 않는다([[RetryingHandLog]]가 한다).
    */
  def catchUp(code: String, finished: Int): Unit = ()

  /** 토너먼트의 핸드 목록(번호 순) */
  def hands(code: String): Future[Vector[ujson.Value]]

  /** 핸드의 행동 목록(순서대로). 다 쓰지 못한 핸드는 비어 있다. */
  def actions(code: String, hand: Int): Future[Vector[ujson.Value]]

/** 시험용 */
final class MemoryHandLog extends HandLog:
  private var records = Map.empty[(String, Int), HandRecord]

  def record(code: String, hand: Int): HandRecord = synchronized(records((code, hand)))

  def write(code: String, record: HandRecord): Future[Done] = synchronized {
    records = records.updated((code, record.summary.hand), record)
    Future.successful(Done)
  }

  def hands(code: String): Future[Vector[ujson.Value]] = synchronized {
    val found = records.toVector.filter(_._1._1 == code).sortBy(_._1._2)
    Future.successful(found.map((_, r) => HandRecord.summaryJson(r.summary)))
  }

  def actions(code: String, hand: Int): Future[Vector[ujson.Value]] = synchronized {
    val found = records.get((code, hand)).fold(Vector.empty)(_.actions)
    Future.successful(found.map(HandRecord.actionJson))
  }

/** `poker.hand_summary`와 `poker.hand_actions`. 표의 열쇠가 같으면 덮어쓰므로 두 번 써도 같다. */
final class CassandraHandLog(system: ActorSystem[?]) extends HandLog:
  private given ExecutionContext = system.executionContext

  // 저장 플러그인의 세션과 나눠 쓰지 않는다. 먼저 만든 쪽의 설정이 남아 플러그인의 키 공간 생성이 건너뛰어진다.
  private val session = CassandraSessionRegistry(system.classicSystem)
    .sessionFor(CassandraSessionSettings())

  // 첫 시도 때 저장소가 답하지 않았어도 다음 쓰기와 조회에서 다시 만든다(Issue 34).
  private val ready = UntilSuccess(() => createTables())

  private def createTables(): Future[Done] =
    for
      _ <- session.executeDDL(
        "CREATE KEYSPACE IF NOT EXISTS poker WITH replication = " +
          "{'class': 'SimpleStrategy', 'replication_factor': 1}"
      )
      _ <- session.executeDDL(
        "CREATE TABLE IF NOT EXISTS poker.hand_summary " +
          "(tournament text, hand int, summary text, PRIMARY KEY (tournament, hand))"
      )
      _ <- session.executeDDL(
        "CREATE TABLE IF NOT EXISTS poker.hand_actions (tournament text, hand int, seq int, " +
          "seat int, bot boolean, street text, action text, amount int, paid int, " +
          "PRIMARY KEY ((tournament, hand), seq))"
      )
      // 서버가 대신한 행동의 이유. 앞 버전이 만든 표에는 없다.
      _ <- session.executeDDL("ALTER TABLE poker.hand_actions ADD IF NOT EXISTS auto text")
    yield Done

  def write(code: String, record: HandRecord): Future[Done] =
    val hand = Integer.valueOf(record.summary.hand)
    ready().flatMap { _ =>
      val actions = record.actions.map { a => () =>
        session.executeWrite(
          "INSERT INTO poker.hand_actions (tournament, hand, seq, seat, bot, street, action, " +
            "amount, paid, auto) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
          code,
          hand,
          Integer.valueOf(a.seq),
          Integer.valueOf(a.seat),
          java.lang.Boolean.valueOf(a.bot),
          a.street,
          a.action,
          Integer.valueOf(a.amount),
          Integer.valueOf(a.paid),
          a.auto.orNull
        )
      }
      HandLog.inOrder(
        actions,
        () =>
          session.executeWrite(
            "INSERT INTO poker.hand_summary (tournament, hand, summary) VALUES (?, ?, ?)",
            code,
            hand,
            ujson.write(HandRecord.summaryJson(record.summary))
          )
      )
    }

  def hands(code: String): Future[Vector[ujson.Value]] =
    ready()
      .flatMap(_ =>
        session.selectAll("SELECT summary FROM poker.hand_summary WHERE tournament = ?", code)
      )
      .map(_.map(row => ujson.read(row.getString("summary"))).toVector)

  def actions(code: String, hand: Int): Future[Vector[ujson.Value]] =
    ready()
      .flatMap(_ =>
        session.selectOne(
          "SELECT hand FROM poker.hand_summary WHERE tournament = ? AND hand = ?",
          code,
          Integer.valueOf(hand)
        )
      )
      .flatMap {
        case None    => Future.successful(Vector.empty)
        case Some(_) => written(code, hand)
      }

  private def written(code: String, hand: Int): Future[Vector[ujson.Value]] =
    session
      .selectAll(
        "SELECT seq, seat, bot, street, action, amount, paid, auto FROM poker.hand_actions " +
          "WHERE tournament = ? AND hand = ?",
        code,
        Integer.valueOf(hand)
      )
      .map(
        _.map(row =>
          HandRecord.actionJson(
            HandAction(
              row.getInt("seq"),
              row.getInt("seat"),
              row.getBoolean("bot"),
              row.getString("street"),
              row.getString("action"),
              row.getInt("amount"),
              row.getInt("paid"),
              Option(row.getString("auto"))
            )
          )
        ).toVector
      )
