package poker.server

import java.nio.charset.StandardCharsets.UTF_8
import java.security.{MessageDigest, SecureRandom}
import java.util.HexFormat

import poker.engine.{Card, Deck}

/** 서버가 정하는 무작위 값. 덱, 첫 버튼, 자리 토큰, 방 코드는 모두 `SecureRandom`으로 만든다. */
final class Dice(random: SecureRandom = SecureRandom()):
  /** 헷갈리는 글자(0, O, 1, I)를 뺀 방 코드의 글자 */
  private val Alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

  def roomCode(): String =
    Seq.fill(6)(Alphabet(random.nextInt(Alphabet.length))).mkString

  /** 128비트 자리 토큰 */
  def token(): String =
    val bytes = new Array[Byte](16)
    random.nextBytes(bytes)
    HexFormat.of().formatHex(bytes)

  def deck(): Vector[Card] = Deck.shuffle(Deck.standard, random.nextInt(_))

  def pick[A](items: Vector[A]): A = items(random.nextInt(items.size))

  def seed(): Long = random.nextLong()

  /** `min` 이상 `max` 이하 */
  def between(min: Long, max: Long): Long = random.nextLong(min, max.max(min) + 1)

/** 자리 토큰은 해시로만 저장하고 비교한다. */
def hashToken(token: String): String =
  HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(UTF_8)))
