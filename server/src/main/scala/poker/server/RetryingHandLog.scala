package poker.server

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.*
import scala.util.{Failure, Success, Try}

import org.apache.pekko.Done
import org.slf4j.LoggerFactory

/** 못 쓴 핸드를 메모리에 들고 있다가 될 때까지 다시 쓴다. 서버 전체에 하나다. 방의 액터와 따로라 액터가 꺼져도 남는다.
  *
  * 저장소가 답하면 한꺼번에 `parallel`개까지 쓴다. 실패하면 새 쓰기를 멈추고, 간격(0.5초에서 2초까지 늘림)을 두고 하나만 보내 본다. 그것이 되면 나머지를 이어
  * 쓴다. 쌓아 두는 핸드는 `capacity`개까지고 넘친 것은 버린다. 메모리에만 두므로 서버를 끄면 못 쓴 것은 사라진다.
  *
  * `write`의 결과는 받아 뒀다는 뜻이고 저장됐다는 뜻이 아니다.
  */
final class RetryingHandLog(
    under: HandLog,
    schedule: (FiniteDuration, () => Unit) => Unit,
    capacity: Int = 10000,
    parallel: Int = 16
)(using ExecutionContext)
    extends HandLog:
  private val log = LoggerFactory.getLogger(classOf[RetryingHandLog])
  private val FirstDelay = 500.millis
  private val MaxDelay = 2.seconds

  /** 쓸 차례를 기다리는 핸드. 실패한 것은 맨 뒤로 가서 하나가 계속 실패해도 다른 것이 시도된다. */
  private val pending = mutable.LinkedHashMap.empty[(String, Int), HandRecord]
  private var inFlight = 0
  private var failing = false

  /** 다시 해 보기로 한 때를 기다리는 중 */
  private var waiting = false
  private var delay = FirstDelay
  private var dropping = false

  def write(code: String, record: HandRecord): Future[Done] =
    synchronized {
      val key = (code, record.summary.hand)
      if pending.size < capacity || pending.contains(key) then pending.update(key, record)
      else if !dropping then
        dropping = true
        log.error("쓰지 못한 핸드가 {}개라 새 핸드 기록은 버립니다", capacity)
    }
    pump()
    Future.successful(Done)

  def hands(code: String): Future[Vector[ujson.Value]] = under.hands(code)

  def actions(code: String, hand: Int): Future[Vector[ujson.Value]] = under.actions(code, hand)

  private def pump(): Unit =
    var next = take()
    while next.isDefined do
      val (key, record) = next.get
      Try(under.write(key._1, record))
        .fold(Future.failed, identity)
        .onComplete(result => done(key, record, result))
      next = take()

  private def take(): Option[((String, Int), HandRecord)] = synchronized {
    val limit = if failing then 1 else parallel
    if waiting || inFlight >= limit then None
    else
      pending.headOption.map { head =>
        pending.remove(head._1)
        inFlight += 1
        head
      }
  }

  private def done(key: (String, Int), record: HandRecord, result: Try[Done]): Unit =
    val retry = synchronized {
      inFlight -= 1
      result match
        case Success(_) =>
          if failing then log.info("핸드 기록을 다시 쓸 수 있습니다. 남은 핸드 {}개", pending.size)
          failing = false
          waiting = false
          dropping = false
          delay = FirstDelay
          None
        case Failure(error) =>
          if !failing then log.error("핸드 기록을 쓰지 못했습니다. 될 때까지 다시 씁니다", error)
          failing = true
          pending.getOrElseUpdate(key, record)
          if waiting then None
          else
            waiting = true
            val after = delay
            delay = (delay * 2).min(MaxDelay)
            Some(after)
    }
    retry match
      case Some(after) =>
        schedule(
          after,
          () =>
            synchronized { waiting = false }
            pump()
        )
      case None => pump()
