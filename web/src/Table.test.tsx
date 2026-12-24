import { render, screen } from '@testing-library/react';
import { expect, test } from 'vitest';
import { seatPositions } from './seats';
import { Table } from './Table';
import { playingState } from './testing';

const send = () => {};

test('내 카드는 앞면, 남의 카드는 뒷면이고 블라인드와 팟이 보인다', () => {
  render(<Table state={playingState()} receivedAt={Date.now()} rejection={null} send={send} />);

  const cards = (seat: number) =>
    [...screen.getByTestId(`seat-cards-${String(seat)}`).children].map((c) =>
      c.getAttribute('aria-label'),
    );
  expect(cards(1)).toEqual(['스페이드 A', '하트 K']);
  expect(cards(2)).toEqual(['뒷면', '뒷면']);
  expect(screen.getByTestId('pot').textContent).toBe('합계 150');
  expect(screen.getByTestId('seat-stack-1').textContent).toBe('2,950');
  expect(screen.getByTestId('seat-bet-2').textContent).toBe('100');
  expect(screen.getByTestId('blinds').textContent).toBe('50 / 100');
  expect(screen.getByTestId('level-time').textContent).toBe('3:00');
  expect(screen.getByTestId('hand-number').textContent).toBe('현재 핸드 #1');
  expect(screen.getByTestId('dealer-button').dataset.seat).toBe('1');
});

test('폴드한 자리는 카드를 지우고 폴드라고 적는다', () => {
  const state = playingState();
  state.seats = state.seats.map((s) => (s.seat === 2 ? { ...s, folded: true } : s));
  render(<Table state={state} receivedAt={Date.now()} rejection={null} send={send} />);

  expect(screen.queryByTestId('seat-cards-2')).toBeNull();
  expect(screen.getByTestId('seat-status-2').textContent).toBe('폴드');
});

test('내 자리는 언제나 아래 가운데다', () => {
  const [first] = seatPositions(playingState().seats, 2);

  expect(first?.seat.seat).toBe(2);
  expect(first?.style.left).toBe('50.00%');
  expect(first?.style.top).toBe('86.00%');
});
