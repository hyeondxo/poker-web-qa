import { act, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Table } from './Table';
import { allInState, playingState } from './testing';
import type { GameState } from './types';

beforeEach(() => {
  vi.useFakeTimers();
});
afterEach(() => {
  vi.useRealTimers();
});

const draw = (state: GameState, send: (message: object) => void = () => {}) =>
  render(<Table state={state} receivedAt={Date.now()} rejection={null} send={send} />);

const pass = (millis: number) => {
  act(() => {
    vi.advanceTimersByTime(millis);
  });
};

const bar = () => screen.getByTestId('time-bar-1').dataset.seconds;
const extra = () => screen.getByTestId('extra-time-1').textContent;

test('시간 막대가 30초를 세고, 다 쓰면 추가 시간의 원이 줄어든다', () => {
  draw(playingState());
  expect([bar(), extra()]).toEqual(['30', '60']);

  pass(12_000);
  expect([bar(), extra()]).toEqual(['18', '60']);

  pass(28_000);
  expect([bar(), extra()]).toEqual(['50', '50']);
});

test('멈췄거나 중단된 판의 시간은 가지 않는다', () => {
  for (const stopped of [{ paused: true }, { aborted: true }]) {
    const view = draw({ ...playingState(), ...stopped });
    pass(20_000);
    expect([bar(), screen.getByTestId('level-time').textContent]).toEqual(['30', '3:00']);
    // 중단된 판에는 추가 시간의 원도 없다.
    expect(screen.queryByTestId('extra-time-1') === null).toBe('aborted' in stopped);
    view.unmount();
  }
});

test('봇의 차례에는 시간 막대가 없다', () => {
  draw(playingState({ toAct: 2, turnRemainingMs: null, legal: null }));

  expect(screen.queryByTestId('time-bar-2')).toBeNull();
  expect(screen.queryByTestId('time-bar-1')).toBeNull();
});

test('행동 기록은 지금 핸드의 사건을 차례대로 적고, 핸드가 바뀌면 새로 적는다', () => {
  const view = draw(allInState());
  const written = () =>
    [...screen.getByTestId('action-log').querySelectorAll('li')].map((li) => li.textContent);

  expect(written()).toEqual([
    '하나: 스몰 블라인드 50',
    '봇1: 빅 블라인드 100',
    '하나: 레이즈 3,000',
    '봇1: 콜 2,900',
    '하나: [A♠ K♥] 공개',
    '봇1: [Q♦ Q♣] 공개',
    '플랍 [2♣ 7♦ 9♥]',
    '턴 [J♠]',
    '리버 [A♣]',
    '하나: 팟에서 6,000 획득',
  ]);

  view.rerender(
    <Table
      state={playingState({ number: 5 })}
      receivedAt={Date.now()}
      rejection={null}
      send={() => {}}
    />,
  );
  expect(screen.getByTestId('action-log').dataset.hand).toBe('5');
  expect(written()).toEqual(['하나: 스몰 블라인드 50', '봇1: 빅 블라인드 100']);
});

test('"나가기"는 leave를 보내고 첫 화면으로 간다', () => {
  window.history.replaceState(null, '', '/t/ABC234#token');
  const send = vi.fn<(message: object) => void>();
  draw(playingState(), send);

  fireEvent.click(screen.getByTestId('table-leave'));

  expect(send.mock.calls).toEqual([[{ type: 'leave' }]]);
  expect(window.location.pathname).toBe('/');
});

test('신호가 끊긴 사람의 자리에만 "끊김"이 있다', () => {
  const state = playingState();
  state.seats = state.seats.map((s) =>
    s.seat === 2 ? { ...s, bot: false, connected: false, extraMs: 60_000 } : s,
  );
  draw(state);

  expect(screen.getByTestId('seat-offline-2').textContent).toBe('끊김');
  expect(screen.queryByTestId('seat-offline-1')).toBeNull();
});

test('행동 기록 창은 접힌 채로 시작하고 눌러 펼친다', () => {
  draw(playingState());
  const toggle = screen.getByTestId('action-log-toggle');

  expect(toggle.getAttribute('aria-expanded')).toBe('false');
  fireEvent.click(toggle);
  expect(toggle.getAttribute('aria-expanded')).toBe('true');
  expect(screen.getByTestId('action-log').classList.contains('open')).toBe(true);
});
