package poker.server

import java.util.SplittableRandom

import poker.engine.*

/** 정해진 규칙과 시드가 있는 난수로 행동하는 봇. 입력은 자기 자리의 [[SeatView]]뿐이라 남의 손패와 덱을 알 수 없다. */
object Bot:

  /** 같은 시드, 핸드, 차례, 자리면 같은 난수다. 서버를 다시 켜도 같은 행동이 나온다. */
  def random(seed: Long, hand: Int, turn: Int, seat: Int): SplittableRandom =
    SplittableRandom(seed + hand * 1_000_003L + turn * 1_009L + seat)

  /** @param view
    *   `legal`이 있는(차례인) 자리의 [[SeatView]]
    */
  def decide(view: ujson.Value, random: SplittableRandom): Action =
    val hand = view("hand")
    val legal = hand("legal")
    val me = view("seats").arr.find(_("seat").num == view("you").num).get
    val stack = me("stack").num.toInt
    val own = me("bet").num.toInt
    val big = hand("bigBlind").num.toInt
    val pot = hand("pot").num.toInt
    val held = cards(me("cards"))
    val board = cards(hand("board"))

    val callTo = legal("callTo").numOpt.map(_.toInt)
    val toCall = callTo.fold(0)(_ - own)
    val range = legal("bet").objOpt.orElse(legal("raiseTo").objOpt)
    val strength =
      (if board.isEmpty then preflop(held) else postflop(held, board)) +
        (random.nextDouble() - 0.5) * 0.15

    def put(target: Double): Option[Action] =
      range.map { r =>
        val amount = target.toInt.max(r("min").num.toInt).min(r("max").num.toInt)
        if legal("bet").isNull then Action.Raise(amount) else Action.Bet(amount)
      }
    def passive: Action =
      if legal("check").bool then Action.Check
      else if callTo.isDefined then Action.Call
      else Action.Fold
    def giveUp: Action = if legal("check").bool then Action.Check else Action.Fold

    val short = stack + own <= big * 12
    val bluff = random.nextDouble() < 0.04
    if (short && strength > 0.55) || strength > 0.92 then
      put(Int.MaxValue.toDouble).getOrElse(passive)
    else if strength > 0.7 || bluff then
      val size = own + toCall + (pot + toCall) * 2 / 3
      if random.nextDouble() < 0.6 then put(size.toDouble).getOrElse(passive) else passive
    else if toCall == 0 then passive
    else
      // 콜에 필요한 승률(팟 대비)과 지불해야 하는 칩의 비중을 함께 본다.
      val odds = toCall.toDouble / (pot + toCall)
      val share = toCall.toDouble / (stack + own).max(1)
      if strength >= odds * 0.6 + share * 0.5 + 0.2 then Action.Call else giveUp

  private def cards(json: ujson.Value): Vector[Card] =
    json.arr.map(c => Card.parse(c.str).get).toVector

  /** 0~1. 페어, 높은 카드, 같은 무늬, 이어진 숫자를 본다. */
  private def preflop(held: Vector[Card]): Double =
    val Vector(high, low) = held.map(_.rank.value).sorted.reverse: @unchecked
    if high == low then 0.55 + high / 35.0
    else
      val suited = if held(0).suit == held(1).suit then 0.06 else 0.0
      val connected = if high - low <= 2 then 0.05 else 0.0
      (high + low) / 56.0 + suited + connected

  /** 0~1. 보드만으로 생기는 족보는 낮게 친다. */
  private def postflop(held: Vector[Card], board: Vector[Card]): Double =
    val mine = HandEvaluator.evaluate(held ++ board).value.category
    val onBoard =
      if board.size == 5 then Some(HandEvaluator.evaluate(board).value.category) else None
    val pairedBoard = board.map(_.rank).distinct.size < board.size
    val base = mine match
      case HandCategory.HighCard     => 0.15
      case HandCategory.OnePair      => if pairedBoard then 0.25 else 0.5
      case HandCategory.TwoPair      => if pairedBoard then 0.45 else 0.72
      case HandCategory.ThreeOfAKind => 0.8
      case HandCategory.Straight     => 0.86
      case HandCategory.Flush        => 0.88
      case _                         => 0.96
    if onBoard.contains(mine) then base * 0.6 else base
