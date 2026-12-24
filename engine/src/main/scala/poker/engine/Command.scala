package poker.engine

/** 차례인 사람의 행동. 올인은 따로 없고, 남은 칩을 모두 넣는 금액이 올인이다.
  *
  * `amount`는 그 라운드에 낸 총액이다.
  */
enum Action:
  case Fold, Check, Call
  case Bet(amount: Int)
  case Raise(amount: Int)

/** 베팅이나 레이즈로 낼 수 있는 총액의 범위. 올인만 되면 둘이 같다. */
final case class AmountRange(min: Int, max: Int)

/** 차례인 사람이 할 수 있는 행동. 할 수 없는 것은 `false`나 `None`이다.
  *
  * @param callTo
  *   콜한 뒤 그 라운드에 낸 총액
  */
final case class LegalActions(
    fold: Boolean,
    check: Boolean,
    callTo: Option[Int],
    bet: Option[AmountRange],
    raiseTo: Option[AmountRange]
)

/** 엔진에 시키는 일. 덱의 순서처럼 밖에서 정하는 값은 여기에 담아 넘긴다. */
enum Command:
  /** 자리마다의 시작 칩. 0은 이미 탈락한 자리다.
    *
    * @param level
    *   시작 레벨(1~11)
    * @param levelDurationSec
    *   레벨 하나의 시간(초)
    * @param levelRemainingSec
    *   시작 레벨의 남은 시간(초). 없으면 `levelDurationSec`
    */
  case SeatPlayers(
      stacks: Map[Int, Int],
      level: Int = 1,
      levelDurationSec: Int = 180,
      levelRemainingSec: Option[Int] = None
  )

  /** 다음 핸드를 나눈다.
    *
    * @param deck
    *   섞은 52장
    * @param button
    *   첫 핸드에만 넣는다. 둘째 핸드부터는 룰로 정한다.
    */
  case StartHand(deck: Vector[Card], button: Option[Int])

  /** 시간이 흐른다. 레벨은 다음 핸드부터 바뀐 블라인드를 쓴다(R04). */
  case Advance(millis: Long)

  case Act(seat: Int, action: Action)

/** 거절 이유 */
enum Rejection:
  // 행동의 거절. 이유가 여러 개면 위의 것이 먼저다.
  case NotYourTurn, IllegalAction, InsufficientChips, BelowMinimum
  // 진행 명령의 거절
  case AlreadySeated, InvalidSeats, HandInProgress, NotEnoughPlayers, InvalidDeck, InvalidLevel,
    InvalidButton, NotSeated, InvalidTime
