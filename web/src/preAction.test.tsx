import { fireEvent, render, screen } from '@testing-library/react';
import { StrictMode } from 'react';
import { expect, test, vi } from 'vitest';
import { money } from './format';
import { Table } from './Table';
import { playingState } from './testing';
import type { GameState, Hand, Legal } from './types';

const legal = (check: boolean, callTo: number | null): Legal => ({
  fold: !check,
  check,
  callTo,
  bet: null,
  raiseTo: null,
});

/** 상대의 차례라 내가 미리 고를 수 있는 상태. 내가 낸 것은 50이고 더 낼 금액은 `toCall` */
const waiting = (toCall: number, hand: Partial<Hand> = {}) =>
  playingState({ toAct: 2, turnRemainingMs: null, legal: null, toCall, ...hand });

/** 내 차례가 된 상태 */
const mine = (value: Legal, hand: Partial<Hand> = {}) =>
  playingState({ turn: 2, legal: value, ...hand });

function draw(first: GameState) {
  const send = vi.fn<(message: object) => void>();
  let at = 1;
  const table = (state: GameState) => (
    <StrictMode>
      <Table state={state} receivedAt={at} rejection={null} send={send} />
    </StrictMode>
  );
  const view = render(table(first));
  return {
    send,
    next: (state: GameState) => {
      at += 1;
      view.rerender(table(state));
    },
  };
}

const actions = (send: ReturnType<typeof draw>['send']) =>
  send.mock.calls.map(([m]) => (m as { action: string }).action);

test('골라 둔 "콜"은 내 차례에 한 번 보낸다', () => {
  const { send, next } = draw(waiting(50));
  expect(screen.getByTestId('pre-call').textContent).toBe('콜 (50)');
  fireEvent.click(screen.getByTestId('pre-call'));
  expect(send).not.toHaveBeenCalled();

  next(mine(legal(false, 100)));

  expect(send.mock.calls).toEqual([
    [{ type: 'act', hand: 1, turn: 2, action: 'call', amount: undefined }],
  ]);
});

test('앞사람의 행동으로 콜 금액이 바뀌면 "콜"은 풀린다', () => {
  const { send, next } = draw(waiting(50));
  fireEvent.click(screen.getByTestId('pre-call'));

  next(waiting(250));
  expect(screen.getByTestId('pre-call').getAttribute('aria-pressed')).toBe('false');
  next(mine(legal(false, 300)));

  expect(send).not.toHaveBeenCalled();
});

test('R11 "폴드"와 "체크/폴드"는 체크할 수 있으면 체크하고 아니면 폴드한다', () => {
  for (const [button, value, action] of [
    ['pre-fold', legal(true, null), 'check'],
    ['pre-fold', legal(false, 100), 'fold'],
    ['pre-check-fold', legal(true, null), 'check'],
    ['pre-check-fold', legal(false, 100), 'fold'],
  ] as const) {
    const { send, next } = draw(waiting(50));
    fireEvent.click(screen.getByTestId(button));
    next(mine(value));
    expect(actions(send)).toEqual([action]);
    document.body.innerHTML = '';
  }
});

test('골라 둔 것은 스트리트가 바뀌면 풀리고, 다시 누르면 풀린다', () => {
  const { send, next } = draw(waiting(50));
  fireEvent.click(screen.getByTestId('pre-fold'));
  next(waiting(0, { street: 'flop' }));
  expect(screen.queryByTestId('pre-call')).toBeNull();
  fireEvent.click(screen.getByTestId('pre-check-fold'));
  fireEvent.click(screen.getByTestId('pre-check-fold'));
  next(mine(legal(true, null), { street: 'flop' }));

  expect(send).not.toHaveBeenCalled();
});

test('BB 표시는 소수 첫째 자리로 반올림하고 정수면 소수점이 없다. 입력은 칩이다', () => {
  expect([money(1275, 'bb', 100), money(1200, 'bb', 100), money(150_000, 'bb', 100)]).toEqual([
    '12.8BB',
    '12BB',
    '1,500BB',
  ]);
  const { send } = draw(playingState());

  fireEvent.click(screen.getByTestId('unit-toggle'));

  expect(screen.getByTestId('pot').textContent).toBe('합계 1.5BB');
  expect(screen.getByTestId('seat-stack-1').textContent).toBe('29.5BB');
  expect(screen.getByTestId('action-raise').textContent).toContain('2BB');
  expect(screen.getByTestId('action-log').textContent).toContain('스몰 블라인드 0.5BB');
  expect(screen.getByTestId<HTMLInputElement>('amount-input').value).toBe('200');
  fireEvent.click(screen.getByTestId('action-raise'));
  expect(send.mock.calls[0]?.[0]).toMatchObject({ amount: 200 });
});
