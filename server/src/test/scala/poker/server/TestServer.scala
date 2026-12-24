package poker.server

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}

import scala.concurrent.Await
import scala.concurrent.duration.*

import org.apache.pekko.actor.typed.ActorSystem

/** 시험용 서버 하나를 띄우고 HTTP로 부른다. */
final class TestServer(val port: Int):
  private val client = HttpClient.newHttpClient()

  def get(path: String): (Int, String) = send(request(path).build())

  def post(path: String, body: String): (Int, ujson.Value) =
    val (status, text) =
      send(request(path).POST(HttpRequest.BodyPublishers.ofString(body)).build())
    (status, ujson.read(text))

  private def request(path: String) =
    HttpRequest.newBuilder(URI.create(s"http://127.0.0.1:$port$path"))

  private def send(request: HttpRequest): (Int, String) =
    val response = client.send(request, HttpResponse.BodyHandlers.ofString())
    (response.statusCode, response.body)

object TestServer:
  def using(body: TestServer => Unit): Unit =
    val env = Env(Dice(), MemoryHandLog(), handPauseMillis = 0)
    given system: ActorSystem[Rooms.Deliver] = ActorSystem(
      Rooms(code => TournamentActor(code, env)),
      "server-test",
      TestConfig.memory
    )
    try
      val rooms = RoomService(system, env.dice, env.handLog)
      val binding = Await.result(HttpServer.start("127.0.0.1", 0, rooms), 10.seconds)
      body(TestServer(binding.localAddress.getPort))
    finally
      system.terminate()
      Await.result(system.whenTerminated, 10.seconds)
