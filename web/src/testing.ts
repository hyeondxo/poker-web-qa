// 화면 테스트가 같이 쓰는 가짜 서버
import { act } from '@testing-library/react';
import { vi } from 'vitest';
import type { GameState, Hand } from './types';

export class FakeSocket {
  static readonly OPEN = 1;
  static instances: FakeSocket[] = [];
  readyState = 1;
  sent: unknown[] = [];
  onopen: (() => void) | null = null;
  onmessage: ((event: { data: string }) => void) | null = null;
  onclose: (() => void) | null = null;

  constructor(readonly url: string) {
    FakeSocket.instances.push(this);
  }

  send(data: string) {
    this.sent.push(JSON.parse(data));
  }

  close() {
    this.readyState = 3;
    this.onclose?.();
  }

  receive(message: object) {
    act(() => {
      this.onmessage?.({ data: JSON.stringify(message) });
    });
  }
}

export function fakeSocket(): () => FakeSocket {
  FakeSocket.instances = [];
  vi.stubGlobal('WebSocket', FakeSocket);
  return () => {
    const last = FakeSocket.instances.at(-1);
    if (!last) throw new Error('WebSocket을 만들지 않았습니다');
    return last;
  };
}

export function lobbyState(extra: Partial<GameState> = {}): GameState {
  const seat = (number: number, nickname: string, bot: boolean) => ({
    seat: number,
    nickname,
    bot,
    stack: null,
    bet: 0,
    inHand: false,
    folded: false,
    cards: null,
    away: false,
    connected: bot ? null : true,
    extraMs: bot ? null : 60000,
  });
  return {
    type: 'state',
    code: 'ABC234',
    you: 1,
    started: false,
    finished: false,
    host: 1,
    paused: false,
    aborted: false,
    levelMinutes: 3,
    seats: [seat(1, '하나', false), seat(2, '봇1', true)],
    ranks: {},
    level: null,
    hand: null,
    ...extra,
  };
}

/** 헤즈업 첫 핸드의 프리플랍. 1번(나)이 버튼이자 스몰 블라인드다. */
export function playingState(hand: Partial<Hand> = {}): GameState {
  const seat = (number: number, nickname: string, bet: number, cards: string[] | null) => ({
    seat: number,
    nickname,
    bot: number !== 1,
    stack: 3000 - bet,
    bet,
    inHand: true,
    folded: false,
    cards,
    away: false,
    connected: number === 1 ? true : null,
    extraMs: number === 1 ? 60_000 : null,
  });
  return lobbyState({
    started: true,
    seats: [seat(1, '하나', 50, ['As', 'Kh']), seat(2, '봇1', 100, null)],
    level: {
      number: 1,
      remainingMs: 180_000,
      smallBlind: 50,
      bigBlind: 100,
      next: { smallBlind: 75, bigBlind: 150 },
    },
    hand: {
      number: 1,
      turn: 1,
      level: 1,
      smallBlind: 50,
      bigBlind: 100,
      button: 1,
      smallBlindSeat: 1,
      bigBlindSeat: 2,
      street: 'preflop',
      board: [],
      pot: 150,
      pots: [],
      replay: null,
      toAct: 1,
      toCall: null,
      turnRemainingMs: 30_000,
      over: false,
      legal: {
        fold: true,
        check: false,
        callTo: 100,
        bet: null,
        raiseTo: { min: 200, max: 3000 },
      },
      events: [
        { type: 'blind', seat: 1, blind: 'small', amount: 50 },
        { type: 'blind', seat: 2, blind: 'big', amount: 100 },
      ],
      ...hand,
    },
  });
}

/** 위의 핸드에서 올인과 콜이 일어나 끝까지 간 결과 */
export function allInState(): GameState {
  const before = playingState();
  const hand = before.hand as Hand;
  const cards = ['Qd', 'Qc'];
  return {
    ...before,
    seats: before.seats.map((s) => ({
      ...s,
      stack: s.seat === 1 ? 6000 : 0,
      bet: 0,
      cards: s.seat === 1 ? s.cards : cards,
    })),
    hand: {
      ...hand,
      street: 'river',
      board: ['2c', '7d', '9h', 'Js', 'Ac'],
      pot: 0,
      toAct: null,
      toCall: null,
      turnRemainingMs: null,
      over: true,
      legal: null,
      replay: { stepMs: 700, cuts: [5, 6, 7, 8] },
      events: [
        ...hand.events,
        { type: 'action', seat: 1, action: 'raise', amount: 3000, paid: 2950, auto: null },
        { type: 'action', seat: 2, action: 'call', amount: 3000, paid: 2900, auto: null },
        {
          type: 'reveal',
          hands: [
            { seat: 1, cards: ['As', 'Kh'] },
            { seat: 2, cards },
          ],
        },
        { type: 'street', street: 'flop', cards: ['2c', '7d', '9h'] },
        { type: 'street', street: 'turn', cards: ['Js'] },
        { type: 'street', street: 'river', cards: ['Ac'] },
        { type: 'award', pot: 0, amount: 6000, winners: [{ seat: 1, amount: 6000 }] },
        { type: 'end' },
      ],
    },
  };
}
