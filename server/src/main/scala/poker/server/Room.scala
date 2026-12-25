package poker.server

import scala.collection.immutable.SortedMap

import poker.engine.*

/** 자리에 앉은 사람이나 봇. 사람의 자리 토큰은 해시만 둔다. */
final case class Player(nickname: String, tokenHash: Option[String]):
  def bot: Boolean = tokenHash.isEmpty

/** 방에서 일어난 일. 차례대로 [[Room.apply]]에 넣으면 방이 되살아난다. */
enum RoomEvent:
  case Created(levelDurationSec: Int)
  case Seated(seat: Int, player: Player)

  /** 시작 전에 자리를 비움 */
  case Unseated(seat: Int)

  /** @param botSeed 봇의 난수 시드 */
  case Started(botSeed: Long)

  /** 엔진의 이벤트. 덱과 손패가 들어 있으므로 밖에 그대로 보내지 않는다. */
  case Game(event: Event)

  /** 차례인 사람이 쓴 시간. 30초에서 먼저 빼고 남으면 그 사람의 추가 시간에서 뺀다(ON01). */
  case TurnSpent(millis: Long)

  /** 시간이 다 돼 다음에 오는 행동을 서버가 했다(ON02). 두 번 이어지면 자리 비움이 된다(ON03). */
  case TimedOut(seat: Int)

  /** 다음에 오는 행동은 자리 비움이라 서버가 바로 한 것이다(ON03) */
  case AwayActed(seat: Int)

  /** 다음에 오는 행동은 그 사람이 직접 한 것이다. 연속 초과를 0부터 다시 센다(ON03). */
  case Chose(seat: Int)

  /** 자리 비움이 풀림 */
  case Returned(seat: Int)

  /** 시작 뒤에 "나가기"를 눌러 자리 비움이 됨(ON10) */
  case WentAway(seat: Int)

  /** 접속한 사람이 없어 멈춤(ON11). `at`은 멈춘 때의 시각이다. */
  case Paused(at: Long)

  /** 사람이 돌아와 이어 감. 그 차례의 30초를 새로 센다. */
  case Resumed

  /** 멈춘 지 30분이 지나 순위 없이 끝남 */
  case Aborted

  /** 시작하지 않은 채 오래 비어 있던 방을 정리함 */
  case Closed

  /** 시나리오로 시작한 판의 처음 값. 테스트 모드만 쓴다. */
  case Preset(extraSpentMillis: Map[Int, Long], away: Set[Int])

/** 방의 거절 이유. 이름이 곧 밖에 보내는 코드의 바탕이다. */
enum RoomError(val code: String):
  case RoomNotFound extends RoomError("ROOM_NOT_FOUND")
  case RoomExists extends RoomError("ROOM_EXISTS")
  case InvalidLevel extends RoomError("INVALID_LEVEL")
  case InvalidNickname extends RoomError("INVALID_NICKNAME")
  case DuplicateNickname extends RoomError("DUPLICATE_NICKNAME")
  case RoomFull extends RoomError("ROOM_FULL")
  case AlreadyStarted extends RoomError("ALREADY_STARTED")
  case NotEnoughPlayers extends RoomError("NOT_ENOUGH_PLAYERS")
  case NotHost extends RoomError("NOT_HOST")
  case NotBot extends RoomError("NOT_BOT")
  case InvalidToken extends RoomError("INVALID_TOKEN")
  case TooLate extends RoomError("TOO_LATE")
  case NotYourTurn extends RoomError("NOT_YOUR_TURN")
  case IllegalAction extends RoomError("ILLEGAL_ACTION")
  case ReplacedTab extends RoomError("REPLACED_TAB")
  case InsufficientChips extends RoomError("INSUFFICIENT_CHIPS")
  case BelowMinimum extends RoomError("BELOW_MINIMUM")

/** 방 하나의 상태
  *
  * @param levelDurationSec
  *   레벨 하나의 시간. 0이면 아직 만들지 않은 방이다.
  * @param botSeed
  *   시작했으면 값이 있다.
  * @param handEvents
  *   진행 중이거나 마지막으로 끝난 핸드의 엔진 이벤트. 덱과 손패가 들어 있다.
  * @param turnRemainingMillis
  *   지금 차례의 30초 가운데 남은 시간
  * @param extraSpentMillis
  *   자리마다 지금까지 쓴 추가 시간
  * @param timeouts
  *   자리마다 이어진 시간 초과의 수
  * @param away
  *   자리 비움인 자리
  * @param autoActions
  *   이 핸드에서 서버가 대신한 행동의 차례 번호와 이유(`timeout`, `away`)
  * @param pausedAt
  *   멈춰 있으면 멈춘 때
  * @param aborted
  *   중단됨으로 끝났는지
  * @param closed
  *   시작하지 않고 정리된 방인지
  */
final case class Room(
    levelDurationSec: Int,
    seats: SortedMap[Int, Player],
    host: Option[Int],
    botSeed: Option[Long],
    game: GameState,
    handEvents: Vector[Event],
    turnRemainingMillis: Long = Room.TurnMillis,
    extraSpentMillis: Map[Int, Long] = Map.empty,
    timeouts: Map[Int, Int] = Map.empty,
    away: Set[Int] = Set.empty,
    autoActions: Map[Int, String] = Map.empty,
    pausedAt: Option[Long] = None,
    aborted: Boolean = false,
    closed: Boolean = false
):
  def extraMillis(seat: Int): Long =
    (Room.ExtraMillis - extraSpentMillis.getOrElse(seat, 0L)).max(0)

  /** 게임이 움직일 수 있는 상태에서 차례인 자리. 멈췄거나 중단됐으면 없다. */
  def toAct: Option[Int] = Betting.toAct(game).filter(_ => running)

  /** 지금 차례의 사람(봇 아님) */
  def humanToAct: Option[Int] = toAct.filter(seats.get(_).exists(!_.bot))

  /** 시작해서 끝나지도 멈추지도 않은 판 */
  def running: Boolean = started && !game.finished && !aborted && pausedAt.isEmpty

  /** 탈락하지 않은 사람. 이 가운데 접속한 사람이 없으면 멈춘다(ON11). 칩 없이 앉아 구경만 하는 자리(시나리오의 `stack` 0)는 뺀다. */
  def remainingHumans: Iterable[Int] =
    seats.collect {
      case (seat, player) if !player.bot && !game.ranks.contains(seat) && playing(seat) => seat
    }

  private def playing(seat: Int): Boolean =
    game.stacks.get(seat).forall(_ > 0) || game.hand.exists(_.players.contains(seat))
  def created: Boolean = levelDurationSec > 0 && !closed
  def started: Boolean = botSeed.isDefined

  def handNumber: Int = game.hand.fold(0)(_.number)

  /** 끝난 핸드의 수. 핸드 번호는 1부터 이어진다. */
  def finishedHands: Int = game.hand.fold(0)(h => if h.over then h.number else h.number - 1)

  /** 지금 차례의 번호. 그 핸드에서 받아들인 행동의 수에 1을 더한다. */
  def turnNumber: Int = handEvents.count(_.isInstanceOf[Event.PlayerActed]) + 1

  /** 다음 핸드를 나눌 때인지 */
  def betweenHands: Boolean = running && game.hand.exists(_.over)

  /** 진행 중이거나 마지막으로 끝난 핸드에 사람이 카드를 받았는지. 마지막 사람이 탈락한 핸드도 참이라 그 결과는 볼 시간을 둔다. */
  def humanDealt: Boolean =
    game.hand.exists(_.players.exists(seats.get(_).exists(!_.bot)))

  def seatOf(tokenHash: String): Option[Int] =
    seats.collectFirst { case (seat, player) if player.tokenHash.contains(tokenHash) => seat }

  def apply(event: RoomEvent): Room =
    event match
      case RoomEvent.Created(duration)    => copy(levelDurationSec = duration)
      case RoomEvent.Seated(seat, player) =>
        val newHost = host.orElse(Option.when(!player.bot)(seat))
        copy(seats = seats.updated(seat, player), host = newHost)
      case RoomEvent.Unseated(seat) =>
        val left = seats.removed(seat)
        // 방장이 나가면 다음 자리의 사람이 방장이 된다.
        val humans = left.filterNot(_._2.bot).keys
        val newHost =
          if host.contains(seat) then Seats.clockwiseFrom(seat, humans).headOption else host
        copy(seats = left, host = newHost)
      case RoomEvent.Started(seed)  => copy(botSeed = Some(seed))
      case RoomEvent.Game(happened) =>
        val kept = happened match
          case _: Event.HandStarted  => Vector(happened)
          case _: Event.TimeAdvanced => handEvents
          case _ => if handEvents.isEmpty then handEvents else handEvents :+ happened
        val next = copy(game = Engine.apply(game, happened), handEvents = kept)
        happened match
          case _: Event.HandStarted =>
            next.copy(turnRemainingMillis = Room.TurnMillis, autoActions = Map.empty)
          case _: Event.PlayerActed | _: Event.StreetDealt =>
            next.copy(turnRemainingMillis = Room.TurnMillis)
          case _ => next
      case RoomEvent.TurnSpent(millis) =>
        humanToAct.fold(this) { seat =>
          val over = (millis - turnRemainingMillis).max(0).min(extraMillis(seat))
          copy(
            turnRemainingMillis = (turnRemainingMillis - millis).max(0),
            extraSpentMillis =
              extraSpentMillis.updated(seat, extraSpentMillis.getOrElse(seat, 0L) + over)
          )
        }
      case RoomEvent.TimedOut(seat) =>
        val count = timeouts.getOrElse(seat, 0) + 1
        copy(
          timeouts = timeouts.updated(seat, count),
          away = if count >= Room.TimeoutsToAway then away + seat else away,
          autoActions = autoActions.updated(turnNumber, "timeout")
        )
      case RoomEvent.AwayActed(_)   => copy(autoActions = autoActions.updated(turnNumber, "away"))
      case RoomEvent.Chose(seat)    => copy(timeouts = timeouts - seat)
      case RoomEvent.Returned(seat) => copy(away = away - seat, timeouts = timeouts - seat)
      case RoomEvent.WentAway(seat) => copy(away = away + seat)
      case RoomEvent.Paused(at)     => copy(pausedAt = Some(at))
      case RoomEvent.Resumed        => copy(pausedAt = None, turnRemainingMillis = Room.TurnMillis)
      case RoomEvent.Aborted        => copy(pausedAt = None, aborted = true)
      case RoomEvent.Closed         => copy(closed = true)
      case RoomEvent.Preset(spent, gone) => copy(extraSpentMillis = spent, away = gone)

object Room:
  val MaxSeats = 6
  val StartingStack = 3000
  val NicknameMax = 10
  val LevelMinutes: Set[Int] = Set(1, 3, 5)
  val DefaultLevelMinutes = 3
  val TurnMillis = 30_000L
  val ExtraMillis = 60_000L
  val TimeoutsToAway = 2

  /** 신호가 이만큼 없으면 끊김으로 본다(ON05) */
  val DisconnectMillis = 15_000L

  /** 멈춘 채 이만큼 지나면 중단한다(ON11). 시작하지 않은 빈 방을 정리하는 시간도 같다. */
  val AbortMillis = 30 * 60_000L

  val empty: Room = Room(0, SortedMap.empty, None, None, GameState.empty, Vector.empty)

  type Decision = Either[RoomError, Vector[RoomEvent]]

  def create(room: Room, levelMinutes: Int): Decision =
    if room.levelDurationSec > 0 then Left(RoomError.RoomExists)
    else if !LevelMinutes(levelMinutes) then Left(RoomError.InvalidLevel)
    else Right(Vector(RoomEvent.Created(levelMinutes * 60)))

  def join(room: Room, nickname: String, tokenHash: String): Decision =
    // 글자 수는 코드 포인트로 센다. 화면(`web/src/nickname.ts`)도 같다.
    val points = nickname.codePoints().toArray.dropWhile(isBlank).reverse.dropWhile(isBlank).reverse
    val name = String(points, 0, points.length)
    for
      _ <- open(room)
      _ <- Either.cond(
        points.length <= NicknameMax && points.exists(isVisible) && !name.exists(_.isControl),
        (),
        RoomError.InvalidNickname
      )
      _ <- Either.cond(!taken(room, name), (), RoomError.DuplicateNickname)
      seat <- freeSeat(room)
    yield Vector(RoomEvent.Seated(seat, Player(name, Some(tokenHash))))

  /** 앞뒤에서 빼는 빈칸. 줄을 바꾸지 않는 빈칸(U+00A0 등)도 넣는다. */
  private def isBlank(point: Int): Boolean =
    Character.isWhitespace(point) || Character.isSpaceChar(point) || point == 0xfeff

  /** 혼자 있어도 화면에 보이는 글자인지. 빈칸, 제어·서식 글자(U+200B, U+200D 등), 앞 글자에 붙는 표시, 글자로 분류되지만 비어 보이는 것은 아니다. */
  private def isVisible(point: Int): Boolean =
    val hiddenType = Character.getType(point).toByte match
      case Character.CONTROL | Character.FORMAT | Character.SURROGATE | Character.NON_SPACING_MARK |
          Character.ENCLOSING_MARK | Character.COMBINING_SPACING_MARK =>
        true
      case _ => false
    !isBlank(point) && !hiddenType && !looksBlank(point)

  /** 한글 채움 글자, 점자 빈칸, 악보의 빈 음표, 아직 정해지지 않았고 보이지 않기로 한 자리 */
  private def looksBlank(point: Int): Boolean =
    point == 0x115f || point == 0x1160 || point == 0x3164 || point == 0xffa0 || point == 0x2800 ||
      point == 0x1d159 || point == 0x2065 || (point >= 0xfff0 && point <= 0xfff8) ||
      (point >= 0xe0000 && point <= 0xe0fff)

  def addBot(room: Room, by: Int): Decision =
    for
      _ <- open(room)
      _ <- hostOnly(room, by)
      seat <- freeSeat(room)
    yield
      val name = Iterator.from(1).map(n => s"봇$n").find(!taken(room, _)).get
      Vector(RoomEvent.Seated(seat, Player(name, None)))

  def removeBot(room: Room, by: Int, seat: Int): Decision =
    for
      _ <- open(room)
      _ <- hostOnly(room, by)
      _ <- Either.cond(room.seats.get(seat).exists(_.bot), (), RoomError.NotBot)
    yield Vector(RoomEvent.Unseated(seat))

  /** 시작 전에 나감. 시작 뒤에 나가는 것(ON10)은 [[walkOut]]이다. */
  def leave(room: Room, by: Int): Decision =
    open(room).map(_ => Vector(RoomEvent.Unseated(by)))

  /** @param button
    *   앉은 자리 가운데 하나를 고르는 값. 서버의 난수를 넣는다.
    * @param deck
    *   섞은 52장
    */
  def start(room: Room, by: Int, botSeed: Long, button: Int, deck: Vector[Card]): Decision =
    for
      _ <- open(room)
      _ <- hostOnly(room, by)
      _ <- Either.cond(room.seats.size >= 2, (), RoomError.NotEnoughPlayers)
    yield
      val stacks = room.seats.keys.map(_ -> StartingStack).toMap
      begin(
        room,
        botSeed,
        Command.SeatPlayers(stacks, levelDurationSec = room.levelDurationSec),
        button,
        deck
      )

  /** 앉은 사람의 칩과 레벨을 정하고 첫 핸드를 나눈다. */
  def begin(
      room: Room,
      botSeed: Long,
      seating: Command.SeatPlayers,
      button: Int,
      deck: Vector[Card]
  ): Vector[RoomEvent] =
    val seated = decideGame(room.game, seating)
    val dealt = decideGame(Engine.replay(seated, room.game), Command.StartHand(deck, Some(button)))
    RoomEvent.Started(botSeed) +: (seated ++ dealt).map(RoomEvent.Game(_))

  /** 사람의 행동(ON09). 번호가 지난 것이면 늦은 것이고, 같은 차례에는 처음 받은 유효한 행동만 받아들인다. */
  def act(room: Room, seat: Int, hand: Int, turn: Int, action: Action): Decision =
    val past = hand < room.handNumber || (hand == room.handNumber && turn < room.turnNumber)
    if past then Left(RoomError.TooLate)
    else if !room.game.hand.exists(h => !h.over) || !room.toAct.contains(seat) then
      Left(RoomError.NotYourTurn)
    else if hand != room.handNumber || turn != room.turnNumber then Left(RoomError.IllegalAction)
    else
      Engine
        .decide(room.game, Command.Act(seat, action))
        .map(RoomEvent.Chose(seat) +: _.map(RoomEvent.Game(_)))
        .left
        .map {
          case Rejection.NotYourTurn       => RoomError.NotYourTurn
          case Rejection.InsufficientChips => RoomError.InsufficientChips
          case Rejection.BelowMinimum      => RoomError.BelowMinimum
          case _                           => RoomError.IllegalAction
        }

  /** 흐른 시간을 레벨과 차례의 시간에 넣는다. 핸드의 레벨은 다음 핸드를 시작할 때 읽는다(R04). */
  def advance(room: Room, millis: Long): Vector[RoomEvent] =
    if !room.running then Vector.empty
    else
      decideGame(room.game, Command.Advance(millis)).map(RoomEvent.Game(_)) ++
        room.humanToAct.map(_ => RoomEvent.TurnSpent(millis))

  /** 시작 뒤의 "나가기"(ON10). 칩이 남은 사람은 자리 비움이 된다. */
  def walkOut(room: Room, seat: Int): Vector[RoomEvent] =
    val playing = room.started && !room.game.finished && !room.aborted &&
      !room.game.ranks.contains(seat)
    Vector(RoomEvent.WentAway(seat)).filter(_ => playing && !room.away(seat))

  /** 차례인 자리를 대신해 체크할 수 있으면 체크, 아니면 폴드한다(ON02, ON03). */
  def forced(room: Room, seat: Int): Vector[RoomEvent] =
    val why =
      if room.away(seat) then RoomEvent.AwayActed(seat) else RoomEvent.TimedOut(seat)
    val action =
      if Betting.legalActions(room.game, seat).exists(_.check) then Action.Check else Action.Fold
    why +: decideGame(room.game, Command.Act(seat, action)).map(RoomEvent.Game(_))

  /** "돌아오기"나 다시 접속(ON03). 자리 비움이 아니면 아무 일도 없다. */
  def comeBack(room: Room, seat: Int): Vector[RoomEvent] =
    Vector(RoomEvent.Returned(seat)).filter(_ => room.away(seat))

  def nextHand(room: Room, deck: Vector[Card]): Vector[RoomEvent] =
    decideGame(room.game, Command.StartHand(deck, None)).map(RoomEvent.Game(_))

  /** 서버가 만든 명령은 거절될 수 없다. 거절되면 서버의 잘못이다. */
  private def decideGame(state: GameState, command: Command): Vector[Event] =
    Engine
      .decide(state, command)
      .fold(reason => sys.error(s"엔진이 서버의 명령을 거절함: $reason"), identity)

  private def open(room: Room): Either[RoomError, Unit] =
    if !room.created then Left(RoomError.RoomNotFound)
    else if room.started then Left(RoomError.AlreadyStarted)
    else Right(())

  private def hostOnly(room: Room, by: Int): Either[RoomError, Unit] =
    Either.cond(room.host.contains(by), (), RoomError.NotHost)

  private def taken(room: Room, name: String): Boolean =
    room.seats.values.exists(_.nickname.equalsIgnoreCase(name))

  private def freeSeat(room: Room): Either[RoomError, Int] =
    (1 to MaxSeats).find(!room.seats.contains(_)).toRight(RoomError.RoomFull)
