package poker.server

import scala.concurrent.Future

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.Http.ServerBinding
import org.apache.pekko.http.scaladsl.server.Directives.*
import org.apache.pekko.http.scaladsl.server.Route

object HttpServer:

  val route: Route =
    path("health"):
      get:
        complete("OK")

  def start(host: String, port: Int)(using system: ActorSystem[?]): Future[ServerBinding] =
    Http().newServerAt(host, port).bind(route)
