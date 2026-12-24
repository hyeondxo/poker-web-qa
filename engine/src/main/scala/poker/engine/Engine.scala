package poker.engine

import scala.annotation.tailrec

/** 엔진의 두 함수. `decide`로 일어날 일을 정하고 `apply`로 상태에 반영한다. */
object Engine:

  /** 명령을 받아들이면 일어날 이벤트를, 아니면 거절 이유를 돌려준다. 상태는 바꾸지 않는다. */
  def decide(state: GameState, command: Command): Either[Rejection, Vector[Event]] =
    command match
      case Command.SeatPlayers(stacks)            => seatPlayers(state, stacks)
      case Command.StartHand(deck, level, button) =>
        startHand(state, deck, level, button).map(proceed(state, _))
      case Command.Act(seat, action) => act(state, seat, action).map(proceed(state, _))

  /** 이벤트 하나를 반영한다. `decide`가 만든 순서대로 넣어야 한다. */
  def apply(state: GameState, event: Event): GameState =
    event match
      case Event.PlayersSeated(stacks) => GameState(stacks, None)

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
          over = false,
          secrets = Secrets(Map.empty, deck)
        )
        GameState(state.stacks, Some(hand))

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
          hand.copy(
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
            secrets = hand.secrets.copy(deck = hand.secrets.deck.drop(cards.size))
          )
        }

  /** 저장한 이벤트로 상태를 되살린다. */
  def replay(events: Iterable[Event], from: GameState = GameState.empty): GameState =
    events.foldLeft(from)(apply)

  private def updateHand(state: GameState)(change: HandState => HandState): GameState =
    require(state.hand.isDefined, "진행 중인 핸드가 없습니다")
    GameState(state.stacks, state.hand.map(change))

  /** 스택에서 핸드로 칩을 옮긴다. 합은 바뀌지 않는다. */
  private def pay(state: GameState, seat: Int, amount: Int): GameState =
    require(amount >= 0 && amount <= state.stacks(seat), "낼 수 없는 금액입니다")
    val paid = updateHand(state) { hand =>
      hand.copy(
        streetBets = hand.streetBets.updated(seat, hand.streetBet(seat) + amount),
        committed = hand.committed.updated(seat, hand.committed.getOrElse(seat, 0) + amount)
      )
    }
    GameState(state.stacks.updated(seat, state.stacks(seat) - amount), paid.hand)

  private def seatPlayers(
      state: GameState,
      stacks: Map[Int, Int]
  ): Either[Rejection, Vector[Event]] =
    val valid =
      stacks.keys.forall(seat => seat >= Seats.Min && seat <= Seats.Max) &&
        stacks.values.forall(_ >= 0) &&
        stacks.values.count(_ > 0) >= 2 &&
        stacks.values.map(_.toLong).sum <= Int.MaxValue
    if state.stacks.nonEmpty then Left(Rejection.AlreadySeated)
    else if !valid then Left(Rejection.InvalidSeats)
    else Right(Vector(Event.PlayersSeated(stacks)))

  private def startHand(
      state: GameState,
      deck: Vector[Card],
      level: Int,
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
    else if level < 1 then Left(Rejection.InvalidLevel)
    else
      positions.toRight(Rejection.InvalidButton).map { positions =>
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

  /** 베팅이 끝났으면 다음 보드를 연다. 물을 사람이 없으면 리버까지 이어서 연다(R10). */
  private def proceed(state: GameState, events: Vector[Event]): Vector[Event] =
    @tailrec
    def loop(current: GameState, all: Vector[Event]): Vector[Event] =
      nextStreet(current) match
        case Some(event) => loop(apply(current, event), all :+ event)
        case None        => all
    loop(replay(events, state), events)

  private def nextStreet(state: GameState): Option[Event] =
    state.hand
      .filter(hand => !hand.over && hand.contenders.size >= 2)
      .filter(hand => hand.street != Street.River && Betting.toAct(state).isEmpty)
      .map { hand =>
        val street = Street.fromOrdinal(hand.street.ordinal + 1)
        val count = if street == Street.Flop then 3 else 1
        Event.StreetDealt(street, hand.secrets.deck.take(count))
      }
