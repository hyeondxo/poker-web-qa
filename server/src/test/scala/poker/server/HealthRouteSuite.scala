package poker.server

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}

import scala.concurrent.Await
import scala.concurrent.duration.*

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.actor.typed.scaladsl.Behaviors

class HealthRouteSuite extends munit.FunSuite:

  private def withServer(body: Int => Unit): Unit =
    given system: ActorSystem[Nothing] = ActorSystem(Behaviors.empty, "health-test")
    try
      val binding = Await.result(HttpServer.start("127.0.0.1", 0), 10.seconds)
      body(binding.localAddress.getPort)
    finally
      system.terminate()
      Await.result(system.whenTerminated, 10.seconds)

  private def get(port: Int, path: String): HttpResponse[String] =
    val request = HttpRequest.newBuilder(URI.create(s"http://127.0.0.1:$port$path")).build()
    HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())

  test("GET /health는 200과 OK를 돌려준다"):
    withServer: port =>
      val response = get(port, "/health")
      assertEquals(response.statusCode, 200)
      assertEquals(response.body, "OK")

  test("없는 경로는 404를 돌려준다"):
    withServer: port =>
      assertEquals(get(port, "/unknown").statusCode, 404)
