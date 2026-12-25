import { fireEvent, render, screen } from '@testing-library/react';
import { expect, test, vi } from 'vitest';
import { ActionBar } from './ActionBar';
import { playingState } from './testing';
import type { Legal } from './types';

const draw = (legal?: Legal) => {
  const send = vi.fn<(message: object) => void>();
  const state = playingState(legal ? { legal } : {});
  render(<ActionBar state={state} receivedAt={1} rejection={null} send={send} />);
  return send;
};

const amount = () => screen.getByTestId<HTMLInputElement>('amount-input').value;

test('레이즈는 총액을, 콜은 더 낼 금액을 보여 주고 핸드와 차례 번호를 함께 보낸다', () => {
  const send = draw();

  expect(screen.getByTestId('action-call').textContent).toContain('50');
  fireEvent.click(screen.getByTestId('preset-pot'));
  expect(amount()).toBe('300');
  fireEvent.click(screen.getByTestId('action-raise'));
  fireEvent.click(screen.getByTestId('action-raise'));

  expect(send.mock.calls).toEqual([
    [{ type: 'act', hand: 1, turn: 1, action: 'raise', amount: 300 }],
  ]);
});

test('−/+와 직접 입력은 서버가 준 범위를 벗어나지 않는다', () => {
  draw();

  fireEvent.click(screen.getByTestId('amount-minus'));
  expect(amount()).toBe('200');
  fireEvent.click(screen.getByTestId('amount-plus'));
  expect(amount()).toBe('300');
  fireEvent.change(screen.getByTestId('amount-input'), { target: { value: '99999' } });
  expect(screen.getByTestId<HTMLButtonElement>('action-raise').disabled).toBe(true);
  fireEvent.blur(screen.getByTestId('amount-input'));
  expect(amount()).toBe('3000');
});

test('F1~F3는 폴드, 콜, 레이즈다. 누르고 있는 반복 입력은 무시한다', () => {
  for (const [key, action] of [
    ['F1', 'fold'],
    ['F2', 'call'],
    ['F3', 'raise'],
  ] as const) {
    const send = draw();
    fireEvent.keyDown(window, { key, repeat: true });
    expect(send).not.toHaveBeenCalled();
    fireEvent.keyDown(window, { key });
    expect(send.mock.calls[0]?.[0]).toMatchObject({ action });
    document.body.innerHTML = '';
  }
});

test('체크할 수 있으면 폴드 버튼이 없고, 올릴 수 없으면 금액 고르기가 없다', () => {
  const send = draw({
    fold: true,
    check: true,
    callTo: null,
    bet: null,
    raiseTo: null,
  });

  expect(screen.queryByTestId('action-fold')).toBeNull();
  expect(screen.queryByTestId('amount-input')).toBeNull();
  fireEvent.keyDown(window, { key: 'F1' });
  expect(send).not.toHaveBeenCalled();
});

test('내 차례가 아니면 버튼이 없다', () => {
  render(
    <ActionBar
      state={playingState({ legal: null, toAct: 2 })}
      receivedAt={1}
      rejection={null}
      send={() => {}}
    />,
  );

  expect(screen.queryByTestId('action-call')).toBeNull();
});

test('자리 비움이면 돌아오기 버튼이 있고, 누르면 return을 보낸다', () => {
  const send = vi.fn();
  const state = playingState({ legal: null, toAct: 2 });
  render(
    <ActionBar
      state={{ ...state, seats: state.seats.map((s) => ({ ...s, away: s.seat === 1 })) }}
      receivedAt={1}
      rejection={null}
      send={send}
    />,
  );

  fireEvent.click(screen.getByTestId('return-button'));
  expect(send).toHaveBeenCalledWith({ type: 'return' });
});
