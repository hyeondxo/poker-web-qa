// 서버가 보내는 메시지의 모양. 형식은 server/README.md에 있다.

export interface AmountRange {
  min: number;
  max: number;
}

export interface Legal {
  fold: boolean;
  check: boolean;
  callTo: number | null;
  bet: AmountRange | null;
  raiseTo: AmountRange | null;
}

export interface Seat {
  seat: number;
  nickname: string;
  bot: boolean;
  stack: number | null;
  bet: number;
  inHand: boolean;
  folded: boolean;
  cards: string[] | null;
  away: boolean;
  /** 신호가 오는지. 봇은 null */
  connected: boolean | null;
  /** 남은 추가 시간. 봇은 null */
  extraMs: number | null;
}

export type HandEvent =
  | { type: 'blind'; seat: number; blind: string; amount: number }
  | {
      type: 'action';
      seat: number;
      action: string;
      amount: number;
      paid: number;
      /** 서버가 대신한 행동의 이유 */
      auto: 'timeout' | 'away' | null;
    }
  | { type: 'street'; street: string; cards: string[] }
  | { type: 'refund'; seat: number; amount: number }
  | { type: 'reveal'; hands: { seat: number; cards: string[] }[] }
  | { type: 'show'; seat: number; cards: string[] }
  | { type: 'muck'; seat: number }
  | { type: 'award'; pot: number; amount: number; winners: { seat: number; amount: number }[] }
  | { type: 'end' };

export interface Hand {
  number: number;
  turn: number;
  level: number;
  smallBlind: number;
  bigBlind: number;
  button: number;
  smallBlindSeat: number | null;
  bigBlindSeat: number;
  street: string;
  board: string[];
  pot: number;
  pots: { amount: number; eligible: number[] }[];
  toAct: number | null;
  /** 내 차례가 아닐 때 콜하려면 더 낼 금액. 내 차례이거나 더 행동할 수 없으면 null */
  toCall: number | null;
  /** 차례인 사람의 30초 가운데 남은 시간. 봇의 차례면 null */
  turnRemainingMs: number | null;
  over: boolean;
  legal: Legal | null;
  events: HandEvent[];
  /** 끝난 핸드를 나눠 보여 주는 방법. 서버가 정하고, 다음 핸드는 이 시간이 지난 뒤에 온다. */
  replay: { stepMs: number; cuts: number[] } | null;
}

export interface Level {
  number: number;
  remainingMs: number;
  smallBlind: number;
  bigBlind: number;
  next: { smallBlind: number; bigBlind: number } | null;
}

export interface GameState {
  type: 'state';
  code: string;
  you: number;
  started: boolean;
  finished: boolean;
  host: number | null;
  paused: boolean;
  aborted: boolean;
  levelMinutes: number;
  seats: Seat[];
  ranks: Partial<Record<string, number>>;
  level: Level | null;
  hand: Hand | null;
}

export type ServerMessage =
  | GameState
  | { type: 'welcome'; order: number }
  | { type: 'ping' }
  | { type: 'replaced' }
  | { type: 'rejected'; reason: string; hand?: number; turn?: number }
  | { type: 'error'; reason: string };
