package poker.server

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.util.concurrent.CompletionException
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.{Await, Future}
import scala.concurrent.duration.*

import com.datastax.oss.driver.api.core.DriverTimeoutException
import org.apache.pekko.Done
import org.apache.pekko.actor.typed.{ActorSystem, Behavior}
import org.apache.pekko.actor.typed.scaladsl.Behaviors

/** 시험용 서버 하나를 띄우고 HTTP로 부른다. */
final class TestServer(val port: Int):
  // 평문 HTTP/2 업그레이드 시도를 끄고, 서버와 같은 HTTP/1.1로만 보낸다.
  private val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()

  def get(path: String): (Int, String) = send(request(path).build())

  def status(method: String, path: String): Int =
    send(request(path).method(method, HttpRequest.BodyPublishers.noBody()).build())._1

  def post(path: String, body: String): (Int, ujson.Value) =
    val (status, text) =
      send(request(path).POST(HttpRequest.BodyPublishers.ofString(body)).build())
    (status, ujson.read(text))

  def postRaw(path: String, body: String): (Int, String) =
    send(request(path).POST(HttpRequest.BodyPublishers.ofString(body)).build())

  private def request(path: String) =
    HttpRequest.newBuilder(URI.create(s"http://127.0.0.1:$port$path"))

  private def send(request: HttpRequest): (Int, String) =
    val response = client.send(request, HttpResponse.BodyHandlers.ofString())
    (response.statusCode, response.body)

object TestServer:
  /** 방이 아무 답도 하지 않는 서버. 저장소가 멈춰 결과를 알 수 없는 상황이다. */
  def silent(body: TestServer => Unit): Unit =
    start(_ => Behaviors.ignore[Rooms.Command], BrokenHandLog)(body)

  def using(body: TestServer => Unit): Unit =
    start(env => Rooms(TournamentActor(_, env, _)), MemoryHandLog())(body)

  /** 테스트 모드를 켠 서버 */
  def testing(body: TestServer => Unit): Unit =
    val bench = AtomicReference[TestBench]()
    start(
      env =>
        Behaviors.setup: context =>
          bench.set(TestBench(env.dice)(using context.system))
          Rooms((code, idle) => TournamentActor(code, bench.get.env(code, env), idle))
      ,
      MemoryHandLog(),
      () => {
        // 액터 시스템이 켜지며 만든다.
        while bench.get == null do Thread.sleep(5)
        Some(bench.get)
      }
    )(body)

  private def start(
      rooms: Env => Behavior[Rooms.Command],
      handLog: HandLog,
      test: () => Option[TestBench] = () => None
  )(body: TestServer => Unit): Unit =
    val env = Env(Dice(), handLog, handPauseMillis = 0, botDelayMillis = (0, 0))
    given system: ActorSystem[Rooms.Command] = ActorSystem(
      rooms(env),
      "server-test",
      TestConfig.memory
    )
    try
      val service = RoomService(system, env.dice, env.handLog)
      val binding = Await.result(HttpServer.start("127.0.0.1", 0, service, test()), 10.seconds)
      try body(TestServer(binding.localAddress.getPort))
      finally Await.result(binding.terminate(3.seconds), 10.seconds): Unit
    finally
      system.terminate()
      Await.result(system.whenTerminated, 10.seconds)

/** 읽지도 쓰지도 못하는 핸드 기록. 저장소가 멈췄을 때 드라이버가 내는 것과 같은 모양으로 실패한다. */
object BrokenHandLog extends HandLog:
  private def failed[A]: Future[A] =
    Future.failed(CompletionException(DriverTimeoutException("Query timed out")))

  def write(code: String, record: HandRecord): Future[Done] = failed
  def hands(code: String): Future[Vector[ujson.Value]] = failed
  def actions(code: String, hand: Int): Future[Vector[ujson.Value]] = failed
