package poker.server

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.*
import scala.util.{Failure, Success, Try}

import org.apache.pekko.Done
import org.slf4j.LoggerFactory

/** 못 쓴 핸드를 메모리에 들고 있다가 될 때까지 다시 쓴다. 서버 전체에 하나다. 방의 액터와 따로라 액터가 꺼져도 남는다.
  *
  * 저장소가 답하면 한꺼번에 `parallel`개까지 쓴다. 실패하면 새 일을 멈추고, 간격(0.5초에서 2초까지 늘림)을 두고 하나만 보내 본다. 그것이 되면 나머지를 이어
  * 쓴다.
  *
  * 메모리에 쌓아 두는 핸드는 `capacity`개까지다. 넘친 핸드와 서버가 꺼지며 사라진 핸드는 저장된 이벤트에서 다시 만든다(`fill`). 그래서 넘친 것은 방 코드와
  * 마지막 핸드 번호만 기억한다(방마다 하나). 채우기는 한 번에 한 방씩, 쌓인 핸드가 상한의 반 이하일 때 한다.
  *
  * `write`의 결과는 받아 뒀다는 뜻이고 저장됐다는 뜻이 아니다.
  */
final class RetryingHandLog(
    under: HandLog,
    fill: (String, Int) => Future[Done],
    schedule: (FiniteDuration, () => Unit) => Unit,
    capacity: Int = 10000,
    parallel: Int = 16
)(using ExecutionContext)
    extends HandLog:
  private val log = LoggerFactory.getLogger(classOf[RetryingHandLog])
  private val FirstDelay = 500.millis
  private val MaxDelay = 2.seconds

  private enum Work:
    case Write(code: String, record: HandRecord)
    case Fill(code: String, finished: Int)

  /** 쓸 차례를 기다리는 핸드. 실패한 것은 맨 뒤로 가서 하나가 계속 실패해도 다른 것이 시도된다. */
  private val pending = mutable.LinkedHashMap.empty[(String, Int), HandRecord]

  /** 채워야 하는 방과 그 방의 마지막으로 끝난 핸드 번호 */
  private val behind = mutable.LinkedHashMap.empty[String, Int]
  private var filling = false
  private var inFlight = 0
  private var failing = false

  /** 다시 해 보기로 한 때를 기다리는 중 */
  private var waiting = false
  private var delay = FirstDelay
  private var overflowing = false

  def write(code: String, record: HandRecord): Future[Done] =
    synchronized {
      val key = (code, record.summary.hand)
      if pending.size < capacity || pending.contains(key) then pending.update(key, record)
      else
        markBehind(code, record.summary.hand)
        if !overflowing then
          overflowing = true
          log.warn("쓰지 못한 핸드가 {}개라 이후의 것은 메모리에 두지 않고 나중에 이벤트에서 다시 만듭니다", capacity)
    }
    pump()
    Future.successful(Done)

  override def catchUp(code: String, finished: Int): Unit =
    if finished > 0 then
      synchronized(markBehind(code, finished))
      pump()

  def hands(code: String): Future[Vector[ujson.Value]] = under.hands(code)

  def actions(code: String, hand: Int): Future[Vector[ujson.Value]] = under.actions(code, hand)

  private def markBehind(code: String, finished: Int): Unit =
    behind.update(code, finished.max(behind.getOrElse(code, 0)))

  private def pump(): Unit =
    var next = take()
    while next.isDefined do
      val work = next.get
      Try(work match
        case Work.Write(code, record)  => under.write(code, record)
        case Work.Fill(code, finished) => fill(code, finished))
        .fold(Future.failed, identity)
        .onComplete(result => done(work, result))
      next = take()

  private def take(): Option[Work] = synchronized {
    val limit = if failing then 1 else parallel
    if waiting || inFlight >= limit then None
    else
      // 저장소가 답하지 않는 동안에는 핸드를 먼저 보내 본다. 채우기 하나가 계속 실패해도 핸드 쓰기가 막히지 않는다.
      val fillNow = !filling && behind.nonEmpty && pending.size <= capacity / 2 &&
        (!failing || pending.isEmpty)
      val work =
        if fillNow then
          val (code, finished) = behind.head
          behind.remove(code)
          filling = true
          Some(Work.Fill(code, finished))
        else
          pending.headOption.map { (key, record) =>
            pending.remove(key)
            Work.Write(key._1, record)
          }
      if work.isDefined then inFlight += 1
      work
  }

  private def done(work: Work, result: Try[Done]): Unit =
    val retry = synchronized {
      inFlight -= 1
      work match
        case _: Work.Fill => filling = false
        case _            => ()
      if pending.size <= capacity / 2 then overflowing = false
      result match
        case Success(_) =>
          if failing then log.info("핸드 기록을 다시 쓸 수 있습니다. 남은 핸드 {}개", pending.size)
          failing = false
          waiting = false
          delay = FirstDelay
          None
        case Failure(error) =>
          if !failing then log.error("핸드 기록을 쓰지 못했습니다. 될 때까지 다시 씁니다", error)
          failing = true
          work match
            case Work.Write(code, record) =>
              pending.getOrElseUpdate((code, record.summary.hand), record)
            case Work.Fill(code, finished) => markBehind(code, finished)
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
