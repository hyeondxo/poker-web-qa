package poker.server

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.{ActorRef, Behavior, SupervisorStrategy}
import org.apache.pekko.persistence.typed.PersistenceId
import org.apache.pekko.persistence.typed.scaladsl.{Effect, EventSourcedBehavior}

import scala.concurrent.duration.*

/** 서버를 켤 때 한 번 쓰고 읽어 본다. 빈 Cassandra에서는 첫 사용 때 키 공간과 표를 만들어 수 초가 걸리므로, 게임의 첫 요청이 그 시간을 떠안지 않게 한다.
  */
object Warmup:
  def apply(): Behavior[ActorRef[Done]] =
    EventSourcedBehavior[ActorRef[Done], RoomEvent, Room](
      PersistenceId("warmup", "server"),
      Room.empty,
      (_, replyTo) => Effect.persist(RoomEvent.Created(0)).thenReply(replyTo)(_ => Done),
      (room, _) => room
    )
      .snapshotWhen((_, _, _) => true)
      .onPersistFailure(SupervisorStrategy.restartWithBackoff(1.second, 5.seconds, 0.1))
