// 화면 테스트가 같이 쓰는 가짜 서버
import { act } from '@testing-library/react';
import { vi } from 'vitest';
import type { GameState } from './types';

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
  });
  return {
    type: 'state',
    code: 'ABC234',
    you: 1,
    started: false,
    finished: false,
    host: 1,
    levelMinutes: 3,
    seats: [seat(1, '하나', false), seat(2, '봇1', true)],
    ranks: {},
    level: null,
    hand: null,
    ...extra,
  };
}
