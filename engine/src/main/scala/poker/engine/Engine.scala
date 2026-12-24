package poker.engine

import scala.annotation.tailrec

/** 엔진의 두 함수. `decide`로 일어날 일을 정하고 `apply`로 상태에 반영한다. */
object Engine:

  /** 명령을 받아들이면 일어날 이벤트를, 아니면 거절 이유를 돌려준다. 상태는 바꾸지 않는다. */
  def decide(state: GameState, command: Command): Either[Rejection, Vector[Event]] =
    command match
      case seat: Command.SeatPlayers       => seatPlayers(state, seat)
      case Command.StartHand(deck, button) =>
        startHand(state, deck, button).map(proceed(state, _))
      case Command.Advance(millis)   => advance(state, millis)
      case Command.Act(seat, action) => act(state, seat, action).map(proceed(state, _))

  /** 이벤트 하나를 반영한다. `decide`가 만든 순서대로 넣어야 한다. */
  def apply(state: GameState, event: Event): GameState =
    event match
      case Event.PlayersSeated(stacks, clock) =>
        GameState(stacks, None, Some(clock), Map.empty)

      case Event.TimeAdvanced(clock) => state.copy(clock = Some(clock))

      case Event.PlayersRanked(ranks) => state.copy(ranks = state.ranks ++ ranks)

      case Event.HandStarted(number, level, positions, deck) =>
        val inPlay = state.stacks.filter(_._2 > 0).keySet
        val blinds = Blinds.ofLevel(level)
        val hand = HandState(
          number = number,
          level = level,
          blinds = blinds,
          positions = positions,
          players = Seats.clockwiseFrom(positions.button, inPlay),
          startingStacks = state.stacks,
          street = Street.Preflop,
          board = Vector.empty,
          streetBets = Map.empty,
          committed = Map.empty,
          folded = Set.empty,
          acted = Set.empty,
          currentBet = blinds.big,
          fullRaiseSize = blinds.big,
          lastActor = positions.bigBlind,
          lastAggressor = None,
          shown = Vector.empty,
          mucked = Vector.empty,
          awarded = 0,
          over = false,
          secrets = Secrets(Map.empty, deck)
        )
        state.copy(hand = Some(hand))

      case Event.BlindPosted(seat, _, amount) => pay(state, seat, amount)

      case Event.HoleCardsDealt(seat, cards) =>
        updateHand(state) { hand =>
          val deck = hand.secrets.deck.filterNot(cards.contains)
          hand.copy(secrets = Secrets(hand.secrets.holeCards.updated(seat, cards), deck))
        }

      case Event.PlayerActed(seat, action, paid) =>
        updateHand(pay(state, seat, paid)) { hand =>
          val total = hand.streetBet(seat)
          // 금액을 올렸으면 폭을 본다. 모자란 올인은 가장 큰 폭을 바꾸지 않는다(R07).
          val increment = (total - hand.currentBet).max(0)
          val aggressive = action match
            case Action.Bet(_) | Action.Raise(_) => true
            case _                               => false
          hand.copy(
            lastAggressor = if aggressive then Some(seat) else hand.lastAggressor,
            currentBet = hand.currentBet.max(total),
            fullRaiseSize = hand.fullRaiseSize.max(increment),
            folded = if action == Action.Fold then hand.folded + seat else hand.folded,
            acted = hand.acted + seat,
            lastActor = seat
          )
        }

      case Event.StreetDealt(street, cards) =>
        updateHand(state) { hand =>
          hand.copy(
            street = street,
            board = hand.board ++ cards,
            streetBets = Map.empty,
            acted = Set.empty,
            currentBet = 0,
            fullRaiseSize = hand.blinds.big,
            lastActor = hand.positions.button,
            lastAggressor = None,
            secrets = hand.secrets.copy(deck = hand.secrets.deck.drop(cards.size))
          )
        }

      case Event.BetReturned(seat, amount) => applyRefund(state, seat, amount)

      case Event.AllInRevealed(hands) =>
        updateHand(state)(hand => hand.copy(shown = hands.map(_._1)))

      case Event.CardsShown(seat, _) =>
        updateHand(state)(hand => hand.copy(shown = hand.shown :+ seat))

      case Event.CardsMucked(seat) =>
        updateHand(state)(hand => hand.copy(mucked = hand.mucked :+ seat))

      case Event.PotAwarded(_, amount, _, winners) => award(state, amount, winners)

      case Event.HandEnded => updateHand(state)(_.copy(over = true))

  private def applyRefund(state: GameState, seat: Int, amount: Int): GameState =
    val returned = updateHand(state) { hand =>
      hand.copy(
        streetBets = hand.streetBets.updated(seat, (hand.streetBet(seat) - amount).max(0)),
        committed = hand.committed.updated(seat, hand.committed(seat) - amount)
      )
    }
    returned.copy(stacks = state.stacks.updated(seat, state.stacks(seat) + amount))

  /** 팟에서 스택으로 칩을 옮긴다. 합은 바뀌지 않는다. */
  private def award(state: GameState, amount: Int, winners: Vector[Payout]): GameState =
    require(winners.map(_.amount).sum == amount, "나눠 주는 금액이 팟과 다릅니다")
    val stacks = winners.foldLeft(state.stacks) { (stacks, payout) =>
      stacks.updated(payout.seat, stacks(payout.seat) + payout.amount)
    }
    state.copy(
      stacks = stacks,
      hand = state.hand.map(hand => hand.copy(awarded = hand.awarded + amount))
    )

  /** 저장한 이벤트로 상태를 되살린다. */
  def replay(events: Iterable[Event], from: GameState = GameState.empty): GameState =
    events.foldLeft(from)(apply)

  private def updateHand(state: GameState)(change: HandState => HandState): GameState =
    require(state.hand.isDefined, "진행 중인 핸드가 없습니다")
    state.copy(hand = state.hand.map(change))

  /** 스택에서 핸드로 칩을 옮긴다. 합은 바뀌지 않는다. */
  private def pay(state: GameState, seat: Int, amount: Int): GameState =
    require(amount >= 0 && amount <= state.stacks(seat), "낼 수 없는 금액입니다")
    val paid = updateHand(state) { hand =>
      hand.copy(
        streetBets = hand.streetBets.updated(seat, hand.streetBet(seat) + amount),
        committed = hand.committed.updated(seat, hand.committed.getOrElse(seat, 0) + amount)
      )
    }
    paid.copy(stacks = state.stacks.updated(seat, state.stacks(seat) - amount))

  private def seatPlayers(
      state: GameState,
      command: Command.SeatPlayers
  ): Either[Rejection, Vector[Event]] =
    import command.{level, levelDurationSec as duration, stacks}
    val remaining = command.levelRemainingSec.getOrElse(duration)
    val valid =
      stacks.keys.forall(seat => seat >= Seats.Min && seat <= Seats.Max) &&
        stacks.values.forall(_ >= 0) &&
        stacks.values.count(_ > 0) >= 2 &&
        stacks.values.map(_.toLong).sum <= Int.MaxValue
    if state.stacks.nonEmpty then Left(Rejection.AlreadySeated)
    else if !valid then Left(Rejection.InvalidSeats)
    else if level < 1 || level > Blinds.levels.size then Left(Rejection.InvalidLevel)
    else if duration < 1 || remaining < 1 || remaining > duration then Left(Rejection.InvalidTime)
    else
      val clock = LevelClock(level, duration * 1000L, remaining * 1000L)
      Right(Vector(Event.PlayersSeated(stacks, clock)))

  private def advance(state: GameState, millis: Long): Either[Rejection, Vector[Event]] =
    state.clock.toRight(Rejection.NotSeated).flatMap { clock =>
      if millis < 0 then Left(Rejection.InvalidTime)
      // 토너먼트가 끝나면 시계를 멈춘다.
      else if state.finished then Right(Vector.empty)
      else Right(Vector(Event.TimeAdvanced(clock.advance(millis))))
    }

  private def startHand(
      state: GameState,
      deck: Vector[Card],
      button: Option[Int]
  ): Either[Rejection, Vector[Event]] =
    val players = state.stacks.filter(_._2 > 0).keySet
    val positions = (state.hand, button) match
      case (None, Some(seat)) if players.contains(seat) => Some(Positions.first(players, seat))
      case (Some(previous), None) => Some(Positions.next(previous.positions, players))
      case _                      => None

    if state.hand.exists(!_.over) then Left(Rejection.HandInProgress)
    else if players.size < 2 then Left(Rejection.NotEnoughPlayers)
    else if deck.size != 52 || deck.distinct.size != 52 then Left(Rejection.InvalidDeck)
    else
      positions.toRight(Rejection.InvalidButton).map { positions =>
        // R04: 핸드의 레벨은 시작할 때 정한다. 앉기 전에는 사람이 없어 여기에 오지 않는다.
        val level = state.clock.get.level
        val blinds = Blinds.ofLevel(level)
        def post(seat: Int, kind: BlindKind, amount: Int) =
          Event.BlindPosted(seat, kind, amount.min(state.stacks(seat)))
        // ON12: 버튼의 왼쪽부터 한 장씩 두 바퀴. 헤즈업에서는 버튼의 왼쪽이 빅 블라인드다.
        val order = Seats.clockwiseFrom(positions.button, players)
        val started =
          Event.HandStarted(state.hand.fold(1)(_.number + 1), level, positions, deck)
        val posted =
          positions.smallBlind.map(post(_, BlindKind.Small, blinds.small)).toVector :+
            post(positions.bigBlind, BlindKind.Big, blinds.big)
        val dealt = order.zipWithIndex.map { (seat, i) =>
          Event.HoleCardsDealt(seat, Vector(deck(i), deck(order.size + i)))
        }
        (started +: posted) ++ dealt
      }

  private def act(
      state: GameState,
      seat: Int,
      action: Action
  ): Either[Rejection, Vector[Event]] =
    // 차례인 자리에만 할 수 있는 행동이 있다.
    Betting.legalActions(state, seat).toRight(Rejection.NotYourTurn).flatMap { legal =>
      val own = state.hand.fold(0)(_.streetBet(seat))
      def allow(allowed: Boolean, paid: => Int) =
        Either.cond(allowed, paid, Rejection.IllegalAction)
      def put(range: Option[AmountRange], amount: Int) =
        range.toRight(Rejection.IllegalAction).flatMap { range =>
          if amount > range.max then Left(Rejection.InsufficientChips)
          else if amount < range.min then Left(Rejection.BelowMinimum)
          else Right(amount - own)
        }
      val paid = action match
        case Action.Fold          => allow(legal.fold, 0)
        case Action.Check         => allow(legal.check, 0)
        case Action.Call          => legal.callTo.toRight(Rejection.IllegalAction).map(_ - own)
        case Action.Bet(amount)   => put(legal.bet, amount)
        case Action.Raise(amount) => put(legal.raiseTo, amount)
      paid.map(chips => Vector(Event.PlayerActed(seat, action, chips)))
    }

  /** 베팅 라운드가 끝났으면 다음 보드를 열고, 더 베팅할 것이 없으면 핸드를 마무리한다. */
  private def proceed(state: GameState, events: Vector[Event]): Vector[Event] =
    @tailrec
    def loop(current: GameState, all: Vector[Event]): Vector[Event] =
      current.hand.filter(hand => !hand.over && Betting.toAct(current).isEmpty) match
        case None       => all
        case Some(hand) =>
          val withChips = hand.contenders.count(current.stacks(_) > 0)
          if withChips >= 2 && hand.street != Street.River then
            val street = Street.fromOrdinal(hand.street.ordinal + 1)
            val count = if street == Street.Flop then 3 else 1
            val event = Event.StreetDealt(street, hand.secrets.deck.take(count))
            loop(apply(current, event), all :+ event)
          else
            val ending = Showdown.finish(current)
            all ++ ending ++ Tournament.rank(replay(ending, current))
    loop(replay(events, state), events)
