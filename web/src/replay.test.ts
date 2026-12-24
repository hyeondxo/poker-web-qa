import { afterEach, expect, test, vi } from 'vitest';
import { createPresenter, cuts, upTo, type Shown } from './replay';
import { allInState, playingState } from './testing';
import type { Hand, Seat } from './types';

afterEach(() => {
  vi.useRealTimers();
});

test('올인 뒤의 결과는 보드를 거리마다 나눠 보여 주고 마지막에 분배한다', () => {
  const before = playingState();
  const after = allInState();

  expect(cuts(before, after)).toEqual([5, 6, 7, 8]);
  const first = upTo(after, 5);
  expect(first.hand?.board).toEqual([]);
  expect(first.hand?.pot).toBe(6000);
  expect(first.seats.map((s) => s.stack)).toEqual([0, 0]);
  expect(upTo(after, 6).hand?.board).toEqual(['2c', '7d', '9h']);
  expect(upTo(after, 8).seats.map((s) => s.stack)).toEqual([0, 0]);
});

test('처음 받은 상태와 차례로 온 상태는 나누지 않는다', () => {
  expect(cuts(null, allInState())).toEqual([]);
  expect(cuts(playingState(), playingState())).toEqual([]);
});

test('보여 주는 동안 온 다음 상태는 끝난 뒤에 보여 준다', () => {
  vi.useFakeTimers();
  const shown: Shown[] = [];
  const presenter = createPresenter((s) => shown.push(s));
  const next = playingState({ number: 2 });

  presenter.push({ state: playingState(), receivedAt: 0 });
  presenter.push({ state: allInState(), receivedAt: 1 });
  presenter.push({ state: next, receivedAt: 2 });

  expect(shown.at(-1)?.state.hand?.board).toEqual([]);
  vi.advanceTimersByTime(700 * 4);
  expect(shown.at(-2)?.state.seats[0]?.stack).toBe(6000);
  expect(shown.at(-1)?.state).toBe(next);
});

test('나눠 보여 주는 동안 앞 핸드의 탈락 순위는 남고 이번 핸드의 순위는 감춘다', () => {
  const state = allInState();
  state.seats = [
    ...state.seats,
    { ...(playingState().seats[1] as Seat), seat: 3, stack: 0, inHand: false, cards: null },
  ];
  state.ranks = { '2': 2, '3': 3 };

  expect(upTo(state, 5).ranks).toEqual({ '3': 3 });
});

test('나눌 자리와 간격은 서버가 준 값을 쓴다', () => {
  vi.useFakeTimers();
  const shown: Shown[] = [];
  const presenter = createPresenter((s) => shown.push(s));
  const after = allInState();
  after.hand = { ...(after.hand as Hand), replay: { stepMs: 100, cuts: [8] } };

  presenter.push({ state: playingState(), receivedAt: 0 });
  presenter.push({ state: after, receivedAt: 1 });

  expect(shown.at(-1)?.state.hand?.events).toHaveLength(8);
  vi.advanceTimersByTime(100);
  expect(shown.at(-1)?.state).toBe(after);
});
