package poker.server

import scala.concurrent.{ExecutionContext, Future}

import org.apache.pekko.{Done, NotUsed}
import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.Source

/** 저장된 이벤트에서 빠진 핸드 기록을 다시 만든다. 표에 요약이 있는 핸드는 다 쓴 것이므로 건너뛴다. */
object Backfill:
  private val Parallel = 16

  /** 1번부터 `finished`번까지 가운데 `log`에 없는 핸드를 `events`(방의 저널을 처음부터)에서 만들어 쓴다. 빠진 것이 없으면 저널을 읽지 않는다.
    * 실패하면 다시 부르면 되고, 이미 쓴 핸드는 건너뛴다. 저널은 흘려 읽어 핸드가 많아도 한 번에 메모리에 올리지 않는다.
    */
  def apply(log: HandLog, events: String => Source[Any, NotUsed])(using
      Materializer,
      ExecutionContext
  ): (String, Int) => Future[Done] =
    (code, finished) =>
      log.hands(code).flatMap { written =>
        val have = written.map(_("hand").num.toInt).toSet
        val missing = (1 to finished).filterNot(have).toSet
        if missing.isEmpty then Future.successful(Done)
        else
          records(events(code))
            .filter(record => missing(record.summary.hand))
            // 마지막으로 빠진 핸드 뒤의 저널은 읽지 않는다.
            .takeWhile(_.summary.hand < missing.max, inclusive = true)
            .mapAsync(Parallel)(record => log.write(code, record))
            .run()
            .map(_ => Done)
      }

  /** 저널의 이벤트를 방에 차례로 넣으며 핸드가 끝날 때마다 기록을 낸다. 서버가 게임 중에 만드는 것([[HandRecord.of]])과 같다. */
  private def records(events: Source[Any, NotUsed]): Source[HandRecord, NotUsed] =
    events
      .collect { case event: RoomEvent => event }
      .scan((Room.empty, Option.empty[HandRecord])) { case ((room, _), event) =>
        val next = room.apply(event)
        val ended = event == RoomEvent.Game(poker.engine.Event.HandEnded)
        next -> Option.when(ended)(HandRecord.of(next)).flatten
      }
      .mapConcat(_._2.toList)
