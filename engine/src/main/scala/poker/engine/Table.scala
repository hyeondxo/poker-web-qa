package poker.engine

/** 자리 번호는 1~9다. 번호가 커지는 쪽이 왼쪽(시계 방향)이고 가장 큰 번호 다음은 처음이다. */
object Seats:
  val Min = 1
  val Max = 9

  /** `seat`의 왼쪽부터 시계 방향으로 놓는다. `seat`이 `seats`에 있으면 맨 뒤다. */
  def clockwiseFrom(seat: Int, seats: Iterable[Int]): Vector[Int] =
    val (left, rest) = seats.toVector.sorted.partition(_ > seat)
    left ++ rest

/** 블라인드 금액 */
final case class Blinds(small: Int, big: Int)

object Blinds:
  /** 레벨 1부터의 블라인드. 마지막 레벨은 계속 유지한다. */
  val levels: Vector[Blinds] = Vector(
    25 -> 50,
    50 -> 100,
    75 -> 150,
    100 -> 200,
    150 -> 300,
    200 -> 400,
    300 -> 600,
    400 -> 800,
    600 -> 1200,
    800 -> 1600,
    1000 -> 2000
  ).map(Blinds(_, _))

  /** `level`은 1 이상 */
  def ofLevel(level: Int): Blinds = levels(level.min(levels.size) - 1)

/** 버튼과 블라인드의 자리.
  *
  * 버튼과 스몰 블라인드 자리는 비어 있을 수 있다(R01의 데드 버튼).
  *
  * @param smallBlindSeat
  *   스몰 블라인드의 자리. 비어 있어도 다음 핸드의 버튼이 된다.
  * @param smallBlindLive
  *   그 자리에 낼 사람이 있는지
  */
final case class Positions(
    button: Int,
    smallBlindSeat: Int,
    bigBlind: Int,
    smallBlindLive: Boolean
):
  def smallBlind: Option[Int] = Option.when(smallBlindLive)(smallBlindSeat)

object Positions:
  /** 첫 핸드(R01, R02).
    *
    * @param players
    *   칩이 있는 자리. 둘 이상이어야 한다.
    * @param button
    *   `players` 가운데 하나. 무작위로 고르는 것은 호출하는 쪽의 일이다.
    */
  def first(players: Set[Int], button: Int): Positions =
    val left = Seats.clockwiseFrom(button, players)
    if players.size == 2 then headsUp(players, left.head)
    else Positions(button, left(0), left(1), smallBlindLive = true)

  /** 다음 핸드. 빅 블라인드를 칩이 남은 다음 자리로 옮긴다(R01, R02). */
  def next(previous: Positions, players: Set[Int]): Positions =
    val bigBlind = Seats.clockwiseFrom(previous.bigBlind, players).head
    if players.size == 2 then headsUp(players, bigBlind)
    else
      Positions(
        button = previous.smallBlindSeat,
        smallBlindSeat = previous.bigBlind,
        bigBlind = bigBlind,
        smallBlindLive = players.contains(previous.bigBlind)
      )

  private def headsUp(players: Set[Int], bigBlind: Int): Positions =
    val other = (players - bigBlind).head
    Positions(other, other, bigBlind, smallBlindLive = true)
