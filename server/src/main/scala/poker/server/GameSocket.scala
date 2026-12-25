package poker.server

import scala.concurrent.Future
import scala.concurrent.duration.*
import scala.util.Try

import org.apache.pekko.actor.typed.{ActorRef, ActorSystem}
import org.apache.pekko.http.scaladsl.model.ws.{Message, TextMessage}
import org.apache.pekko.http.scaladsl.server.Directives.*
import org.apache.pekko.http.scaladsl.server.Route
import org.apache.pekko.stream.OverflowStrategy
import org.apache.pekko.stream.scaladsl.{Flow, Sink}
import org.apache.pekko.stream.typed.scaladsl.ActorSource

import poker.engine.Action

/** 화면 하나의 WebSocket. 토큰은 주소가 아니라 첫 메시지로 받아 서버의 기록에 남지 않게 한다. */
object GameSocket:
  private val MaxMessage = 2048
  private val Done = "\u0000done"

  def route(rooms: RoomService, code: String)(using system: ActorSystem[?]): Route =
    handleWebSocketMessages(flow(rooms, code))

  private def flow(rooms: RoomService, code: String)(using
      system: ActorSystem[?]
  ): Flow[Message, Message, Any] =
    val (screen, source) = ActorSource
      .actorRef[String](
        completionMatcher = { case Done => () },
        failureMatcher = PartialFunction.empty,
        bufferSize = 64,
        overflowStrategy = OverflowStrategy.dropHead
      )
      .preMaterialize()

    var token: Option[String] = None // mapAsync(1) 안에서만 읽고 쓴다.
    val sink = Flow[Message]
      .mapAsync(1) {
        case text: TextMessage =>
          text.textStream
            .limitWeighted(MaxMessage)(_.length.toLong)
            .runFold("")(_ + _)
        case other => Future.failed(IllegalArgumentException("글자 메시지만 받습니다"))
      }
      .mapAsync(1) { text =>
        receive(rooms, code, screen, token, text).map { next =>
          token = next
        }(using system.executionContext)
      }
      .to(Sink.onComplete(_ => screen ! Done))

    Flow.fromSinkAndSourceCoupled(sink, source.map(TextMessage(_)))

  /** 메시지 하나를 처리하고, 이 연결의 토큰을 돌려준다. */
  private def receive(
      rooms: RoomService,
      code: String,
      screen: ActorRef[String],
      token: Option[String],
      text: String
  )(using system: ActorSystem[?]): Future[Option[String]] =
    import system.executionContext
    val json = Try(ujson.read(text).obj).toOption
    def field(name: String) = json.flatMap(_.get(name))
    def int(name: String) = field(name).flatMap(_.numOpt).filter(_.isValidInt).map(_.toInt)

    def reject(reason: String): Unit =
      val answer = ujson.Obj("type" -> "rejected", "reason" -> reason)
      int("hand").foreach(answer("hand") = _)
      int("turn").foreach(answer("turn") = _)
      screen ! ujson.write(answer)

    def keep(next: Option[String]) = Future.successful(next)

    field("type").flatMap(_.strOpt) match
      case Some("hello") =>
        field("token").flatMap(_.strOpt) match
          case Some(given_) =>
            // `order`는 다시 접속하는 탭이 앞서 받은 번호다. 없으면 새로 연 탭이다(ON08).
            val order = field("order").flatMap(_.numOpt).map(_.toLong)
            rooms.subscribe(code, given_, screen, order).map {
              case Right(_)    => Some(given_)
              case Left(error) =>
                screen ! ujson.write(ujson.Obj("type" -> "error", "reason" -> error.code))
                screen ! Done
                None
            }
          case None =>
            reject("BAD_REQUEST")
            keep(token)
      case Some("pong") =>
        token.foreach(_ => rooms.signal(code, screen))
        keep(token)
      case Some("leave") =>
        token match
          case None =>
            reject("INVALID_TOKEN")
            keep(token)
          case Some(own) =>
            rooms
              .leave(code, own, screen)
              .map(_.left.foreach(error => reject(error.code)))
              .recover { case _ => () }
              .map(_ => token)
      case Some("return") =>
        token match
          case None =>
            reject("INVALID_TOKEN")
            keep(token)
          case Some(own) =>
            rooms
              .comeBack(code, own)
              .map(_.left.foreach(error => reject(error.code)))
              .recover { case _ => () }
              .map(_ => token)
      case Some("act") =>
        (token, int("hand"), int("turn"), action(field("action"), field("amount"))) match
          case (None, _, _, _) =>
            reject("INVALID_TOKEN")
            keep(token)
          case (Some(own), Some(hand), Some(turn), Some(chosen)) =>
            rooms
              // `seat`은 적지 않아도 된다. 적었는데 이 연결의 자리가 아니면 거절한다.
              .act(code, own, hand, turn, chosen, screen, int("seat"))
              .map(_.left.foreach(error => reject(error.code)))
              // 저장 결과를 알 수 없으면 거절이라고 답하지 않는다. 되살린 상태가 다시 간다.
              .recover { case _ => () }
              .map(_ => token)
          case _ =>
            reject("BAD_REQUEST")
            keep(token)
      case _ =>
        reject("BAD_REQUEST")
        keep(token)

  /** 금액은 그 라운드에 낸 총액이다. 32비트를 넘는 값은 끝 값으로 줄여 엔진이 거절하게 한다. */
  private def action(name: Option[ujson.Value], amount: Option[ujson.Value]): Option[Action] =
    def whole = amount.flatMap(_.numOpt).filter(n => n == math.rint(n)).map(_.toInt)
    name.flatMap(_.strOpt).flatMap {
      case "fold"  => Some(Action.Fold)
      case "check" => Some(Action.Check)
      case "call"  => Some(Action.Call)
      case "bet"   => whole.map(Action.Bet(_))
      case "raise" => whole.map(Action.Raise(_))
      case _       => None
    }
