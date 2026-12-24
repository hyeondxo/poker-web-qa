package poker.server

import java.util.concurrent.{CompletionException, TimeoutException}
import scala.concurrent.Future
import scala.util.Try

import com.datastax.oss.driver.api.core.DriverException
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.Http.ServerBinding
import org.apache.pekko.http.scaladsl.model.*
import org.apache.pekko.http.scaladsl.server.Directives.*
import org.apache.pekko.http.scaladsl.server.{ExceptionHandler, Route}

object HttpServer:

  def route(rooms: RoomService)(using ActorSystem[?]): Route =
    concat(
      path("health")(get(complete("OK"))),
      path("ws" / "rooms" / Segment)(code => GameSocket.route(rooms, code)),
      pathPrefix("api" / "rooms")(handleExceptions(unknownResult)(api(rooms)))
    )

  /** 방이나 저장소가 제때 답하지 않으면 처리했는지 알 수 없다. 거절이 아니므로 따로 정한 코드로 답한다. */
  private def unknownResult(using system: ActorSystem[?]): ExceptionHandler =
    ExceptionHandler {
      case failure if noAnswer(failure) =>
        system.log.error("처리 결과를 알 수 없습니다", failure)
        error(StatusCodes.InternalServerError, "RESULT_UNKNOWN")
    }

  /** 방에 묻는 시간이 넘었거나 저장소가 실패한 것인지. 핸드 기록의 조회는 드라이버의 실패를 감싸서 준다. */
  private def noAnswer(failure: Throwable): Boolean =
    failure match
      case _: TimeoutException | _: DriverException => true
      case wrapped: CompletionException             => noAnswer(wrapped.getCause)
      case _                                        => false

  def start(host: String, port: Int, rooms: RoomService)(using
      system: ActorSystem[?]
  ): Future[ServerBinding] =
    Http().newServerAt(host, port).bind(route(rooms))

  private def api(rooms: RoomService): Route =
    concat(
      pathEndOrSingleSlash(post(body(create(rooms, _)))),
      path(Segment)(code => get(onSuccess(rooms.get(code))(reply(_)(roomJson(code, _))))),
      path(Segment / "hands")(code =>
        get(onSuccess(rooms.hands(code))(list => ok(ujson.Obj("hands" -> ujson.Arr.from(list)))))
      ),
      path(Segment / "hands" / IntNumber / "actions")((code, hand) =>
        get(
          onSuccess(rooms.actions(code, hand))(list =>
            ok(ujson.Obj("actions" -> ujson.Arr.from(list)))
          )
        )
      ),
      path(Segment / "join"): code =>
        post(body(json => field(json, "nickname")(_.strOpt)(join(rooms, code, _)))),
      path(Segment / "commands"): code =>
        post(body(command(rooms, code, _)))
    )

  private def create(rooms: RoomService, json: ujson.Value): Route =
    field(json, "nickname")(_.strOpt): nickname =>
      val minutes = json.obj
        .get("levelMinutes")
        .fold(Some(Room.DefaultLevelMinutes))(_.numOpt.filter(_.isValidInt).map(_.toInt))
      val quick = json.obj.get("quick").fold(Some(false))(_.boolOpt)
      minutes.zip(quick) match
        case Some((m, q)) => onSuccess(rooms.create(nickname, m, q))(reply(_)(ticketJson))
        case None         => badRequest

  private def join(rooms: RoomService, code: String, nickname: String): Route =
    onSuccess(rooms.join(code, nickname))(reply(_)(ticketJson))

  private def command(rooms: RoomService, code: String, json: ujson.Value): Route =
    field(json, "token")(_.strOpt): token =>
      val seat = json.obj.get("seat").flatMap(_.numOpt).filter(_.isValidInt).map(_.toInt)
      val command = json.obj.get("type").flatMap(_.strOpt).flatMap {
        case "addBot"    => Some(LobbyCommand.AddBot)
        case "removeBot" => seat.map(LobbyCommand.RemoveBot(_))
        case "leave"     => Some(LobbyCommand.Leave)
        case "start"     => Some(LobbyCommand.Start)
        case _           => None
      }
      command.fold(badRequest): command =>
        onSuccess(rooms.lobby(code, token, command))(reply(_)(_ => ujson.Obj()))

  private def body(inner: ujson.Value => Route): Route =
    entity(as[String]): text =>
      Try(ujson.read(text)).toOption.filter(_.objOpt.isDefined).fold(badRequest)(inner)

  private def field[A](json: ujson.Value, name: String)(read: ujson.Value => Option[A])(
      inner: A => Route
  ): Route =
    json.obj.get(name).flatMap(read).fold(badRequest)(inner)

  private def badRequest: Route = error(StatusCodes.BadRequest, "BAD_REQUEST")

  private def reply[A](result: Either[RoomError, A])(json: A => ujson.Value): Route =
    result match
      case Right(value) => ok(json(value))
      case Left(reason) =>
        val status = reason match
          case RoomError.RoomNotFound                             => StatusCodes.NotFound
          case RoomError.InvalidToken                             => StatusCodes.Unauthorized
          case RoomError.NotHost                                  => StatusCodes.Forbidden
          case RoomError.InvalidLevel | RoomError.InvalidNickname => StatusCodes.BadRequest
          case _                                                  => StatusCodes.Conflict
        error(status, reason.code)

  private def ok(json: ujson.Value): Route = respond(StatusCodes.OK, json)

  private def error(status: StatusCode, code: String): Route =
    respond(status, ujson.Obj("error" -> code))

  private def respond(status: StatusCode, json: ujson.Value): Route =
    complete(
      HttpResponse(status, entity = HttpEntity(ContentTypes.`application/json`, ujson.write(json)))
    )

  private def ticketJson(ticket: Ticket): ujson.Value =
    ujson.Obj("code" -> ticket.code, "seat" -> ticket.seat, "token" -> ticket.token)

  /** 토큰 없이 누구나 볼 수 있는 것. 닉네임과 자리만 담는다. */
  private def roomJson(code: String, room: Room): ujson.Value =
    ujson.Obj(
      "code" -> code.toUpperCase(java.util.Locale.ROOT),
      "started" -> room.started,
      "levelMinutes" -> room.levelDurationSec / 60,
      "host" -> room.host.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
      "seats" -> ujson.Arr.from(room.seats.map { (seat, player) =>
        ujson.Obj("seat" -> seat, "nickname" -> player.nickname, "bot" -> player.bot)
      })
    )
