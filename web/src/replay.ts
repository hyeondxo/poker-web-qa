// 올인 뒤의 공개, 남은 보드, 분배는 상태 하나에 함께 온다. 받은 상태를 줄 세워 차례대로 보여 주고,
// 보여 주는 동안 온 다음 핸드의 상태가 덮지 않게 한다. 룰은 계산하지 않고 서버의 events를 나눠 보여 주기만 한다.
import type { GameState, HandEvent } from './types';

export const STEP_MILLIS = 700;
/** 이보다 많이 밀리면(봇끼리 빠르게 진행할 때) 중간 상태를 건너뛴다. */
const MAX_WAITING = 6;

/** 앞의 상태에서 이어서 차례대로 보여 줄 때, 단계마다 보여 줄 events의 길이. 나눌 것이 없으면 빈 배열. */
export function cuts(previous: GameState | null, next: GameState): number[] {
  const hand = next.hand;
  if (!previous || !hand?.over) return [];
  const shown = previous.hand?.number === hand.number ? previous.hand.events.length : 0;
  const fresh = hand.events.slice(shown);
  if (!fresh.some((e) => e.type === 'street' || e.type === 'reveal')) return [];
  const firstAward = hand.events.findIndex((e, i) => i >= shown && e.type === 'award');
  return hand.events.flatMap((e, i) =>
    i >= shown && (e.type === 'street' || i === firstAward) ? [i] : [],
  );
}

type Of<T extends HandEvent['type']> = Extract<HandEvent, { type: T }>;

/** events의 앞 `length`개까지만 일어난 것처럼 보이는 상태 */
export function upTo(state: GameState, length: number): GameState {
  const hand = state.hand;
  if (!hand || length >= hand.events.length) return state;
  const seen = hand.events.slice(0, length);
  const pending = hand.events.slice(length);
  const awards = pending.filter((e): e is Of<'award'> => e.type === 'award');
  const won = awards.flatMap((e) => e.winners);
  // 아직 보여 주지 않은 분배만큼 스택에서 빼고 팟에 둔다.
  const seats = state.seats.map((seat) => {
    const later = won.filter((w) => w.seat === seat.seat).reduce((sum, w) => sum + w.amount, 0);
    const revealed = seen.some(
      (e) =>
        (e.type === 'reveal' && e.hands.some((h) => h.seat === seat.seat)) ||
        (e.type === 'show' && e.seat === seat.seat),
    );
    return {
      ...seat,
      stack: seat.stack === null ? null : seat.stack - later,
      cards: seat.seat === state.you || revealed ? seat.cards : null,
    };
  });
  return {
    ...state,
    seats,
    finished: false,
    // 이 핸드의 탈락 순위는 분배를 보여 주기 전에는 감춘다. 앞 핸드에 탈락한 자리의 순위는 남긴다.
    ranks: Object.fromEntries(
      Object.entries(state.ranks).filter(
        ([number]) => !state.seats.some((s) => String(s.seat) === number && s.inHand),
      ),
    ),
    hand: {
      ...hand,
      events: seen,
      over: false,
      toAct: null,
      legal: null,
      board: seen.flatMap((e) => (e.type === 'street' ? e.cards : [])),
      pot: awards.reduce((sum, e) => sum + e.amount, 0),
    },
  };
}

export interface Shown {
  state: GameState;
  receivedAt: number;
}

export function createPresenter(show: (shown: Shown) => void) {
  let waiting: Shown[] = [];
  let timer: ReturnType<typeof setTimeout> | undefined;
  let previous: GameState | null = null;

  const step = (shown: Shown, lengths: number[]) => {
    const [length, ...rest] = lengths;
    if (length === undefined) {
      timer = undefined;
      show(shown);
      drain();
      return;
    }
    show({ ...shown, state: upTo(shown.state, length) });
    timer = setTimeout(() => {
      step(shown, rest);
    }, STEP_MILLIS);
  };

  const drain = () => {
    while (timer === undefined) {
      const next = waiting.shift();
      if (!next) return;
      const lengths = cuts(previous, next.state);
      previous = next.state;
      if (lengths.length > 0) step(next, lengths);
      else show(next);
    }
  };

  return {
    push(shown: Shown) {
      waiting.push(shown);
      if (waiting.length > MAX_WAITING) waiting = [shown];
      drain();
    },
    dispose() {
      clearTimeout(timer);
      waiting = [];
    },
  };
}
