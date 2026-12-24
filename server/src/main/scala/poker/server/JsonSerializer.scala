package poker.server

import java.nio.charset.StandardCharsets.UTF_8

import org.apache.pekko.serialization.SerializerWithStringManifest

/** Pekko가 이벤트와 스냅샷을 저장할 때 쓴다. 저장된 값은 [[Codec]]의 JSON이다. */
final class JsonSerializer extends SerializerWithStringManifest:
  private val EventManifest = "event"
  private val RoomManifest = "room"

  def identifier: Int = 7001

  def manifest(value: AnyRef): String = value match
    case _: RoomEvent => EventManifest
    case _: Room      => RoomManifest
    case other        => throw IllegalArgumentException(s"저장할 수 없는 ${other.getClass}")

  def toBinary(value: AnyRef): Array[Byte] =
    val json = value match
      case event: RoomEvent => Codec.event(event)
      case room: Room       => Codec.room(room)
      case other            => throw IllegalArgumentException(s"저장할 수 없는 ${other.getClass}")
    ujson.write(json).getBytes(UTF_8)

  def fromBinary(bytes: Array[Byte], manifest: String): AnyRef =
    val json = ujson.read(String(bytes, UTF_8))
    manifest match
      case EventManifest => Codec.readEvent(json)
      case RoomManifest  => Codec.readRoom(json)
      case other         => throw IllegalArgumentException(s"모르는 manifest $other")
