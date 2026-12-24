package poker.engine

/** 차례인 사람의 행동 */
enum Action:
  case Fold, Check, Call

/** 엔진에 시키는 일. 덱의 순서처럼 밖에서 정하는 값은 여기에 담아 넘긴다. */
enum Command:
  /** 자리마다의 시작 칩. 0은 이미 탈락한 자리다. */
  case SeatPlayers(stacks: Map[Int, Int])

  /** 다음 핸드를 나눈다.
    *
    * @param deck
    *   섞은 52장
    * @param level
    *   블라인드 레벨(1부터)
    * @param button
    *   첫 핸드에만 넣는다. 둘째 핸드부터는 룰로 정한다.
    */
  case StartHand(deck: Vector[Card], level: Int, button: Option[Int])

  case Act(seat: Int, action: Action)

/** 거절 이유 */
enum Rejection:
  // 행동의 거절. 이유가 여러 개면 위의 것이 먼저다.
  case NotYourTurn, IllegalAction, InsufficientChips, BelowMinimum
  // 진행 명령의 거절
  case AlreadySeated, InvalidSeats, HandInProgress, NotEnoughPlayers, InvalidDeck, InvalidLevel,
    InvalidButton
