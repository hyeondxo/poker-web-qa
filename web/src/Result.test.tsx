import { render, screen } from '@testing-library/react';
import { expect, test } from 'vitest';
import { Table } from './Table';
import { playingState } from './testing';
import type { GameState } from './types';

/** 네 명이 끝낸 상태. 2번이 우승했고 3번과 4번은 같은 핸드에 같은 칩으로 탈락했다(R22). */
function fourPlayers(extra: Partial<GameState>): GameState {
  const base = playingState();
  const [me, other] = base.seats as [GameState['seats'][number], GameState['seats'][number]];
  return {
    ...base,
    seats: [
      me,
      other,
      { ...other, seat: 3, nickname: '봇2' },
      { ...other, seat: 4, nickname: '봇3' },
    ],
    hand: base.hand && { ...base.hand, legal: null, toAct: null, turnRemainingMs: null },
    ...extra,
  };
}

const draw = (state: GameState) =>
  render(<Table state={state} receivedAt={Date.now()} rejection={null} send={() => {}} />);

const rows = () =>
  screen
    .getAllByTestId(/^result-row-/)
    .map((row) => `${row.dataset.testid ?? ''} ${row.textContent}`);

test('R22 결과는 1위부터이고 같은 순위는 "공동"이다', () => {
  draw(fourPlayers({ finished: true, ranks: { '1': 2, '2': 1, '3': 3, '4': 3 } }));

  expect(screen.getByTestId('finished').querySelector('h2')?.textContent).toBe('봇1 우승');
  expect(rows()).toEqual([
    'result-row-2 1위봇1',
    'result-row-1 2위하나 (나)',
    'result-row-3 공동 3위봇2',
    'result-row-4 공동 3위봇3',
  ]);
  expect(screen.getByTestId('new-tournament').getAttribute('href')).toBe('/');
  expect(screen.queryByTestId('action-bar')).toBeNull();
  // 마지막 핸드의 내 손패는 그대로 보인다.
  expect(screen.getByTestId('seat-cards-1').children).toHaveLength(2);
});

test('중단됨은 순위 없이 참가자만 보인다', () => {
  draw(fourPlayers({ aborted: true, ranks: {} }));

  expect(screen.getByTestId('aborted').querySelector('h2')?.textContent).toBe('중단됨');
  expect(rows()).toEqual([
    'result-row-1 하나 (나)',
    'result-row-2 봇1',
    'result-row-3 봇2',
    'result-row-4 봇3',
  ]);
  expect(screen.getByTestId('new-tournament')).toBeTruthy();
  expect(screen.queryByTestId('table-leave')).toBeNull();
});

test('멈춘 판에는 안내가 있고 행동 영역은 남는다', () => {
  draw(fourPlayers({ paused: true }));

  expect(screen.getByTestId('paused').textContent).toBe('접속한 사람이 없어 멈췄습니다');
  expect(screen.getByTestId('action-bar')).toBeTruthy();
  expect(screen.queryByTestId('finished')).toBeNull();
});

test('중단된 판에서 끝난 핸드에 칩을 모두 잃은 자리는 탈락이고 남은 인원에서 빠진다', () => {
  const state = fourPlayers({ aborted: true, ranks: {} });
  state.seats = state.seats.map((s) => (s.seat === 1 ? { ...s, stack: 0 } : s));
  state.hand = state.hand && { ...state.hand, over: true };
  draw(state);

  expect(screen.getByTestId('seat-status-1').textContent).toBe('탈락');
  expect(screen.getByTestId('players-left').textContent).toBe('3 / 4');
  expect(screen.queryByTestId('extra-time-1')).toBeNull();
});
