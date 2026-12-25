import type { CSSProperties } from 'react';
import { CardBack, CardFace } from './Card';
import type { Money } from './format';
import type { Seat } from './types';

interface Props {
  seat: Seat;
  style: CSSProperties;
  me: boolean;
  acting: boolean;
  button: boolean;
  rank: number | undefined;
  won: number;
  money: Money;
  /** 차례인 사람의 30초 가운데 남은 시간. 시간 막대를 그리지 않으면 null */
  turnMs: number | null;
  /** 핸드가 끝났는지. 끝났는데 칩이 없으면 탈락이다(중단된 판은 순위가 없음). */
  handOver: boolean;
  /** 남은 추가 시간. 초록 원을 그리지 않으면 null */
  extraMs: number | null;
}

/** 서버의 차례 시간(30초)과 추가 시간(60초). 막대의 길이를 정할 때만 쓴다. */
const TURN_MS = 30_000;
const EXTRA_MS = 60_000;

/** 자리 하나: 아바타, 카드, 이름표, 그 앞의 칩 */
export function SeatBox({ seat, style, me, acting, button, rank, won, turnMs, extraMs, handOver, money }: Props) {
  const id = String(seat.seat);
  // 순위가 정해졌으면 마지막 핸드에 카드를 받았어도 탈락한 자리다.
  const out = seat.stack === 0 && (!seat.inHand || rank !== undefined || handOver);
  const allIn = seat.stack === 0 && seat.inHand && !seat.folded;
  const status = out
    ? rank === undefined
      ? '탈락'
      : `${String(rank)}위`
    : seat.folded
      ? '폴드'
      : allIn
        ? '올인'
        : seat.away
          ? '자리 비움'
          : null;
  const classes = ['seat', me && 'me', acting && 'acting', (seat.folded || out) && 'dim'];
  return (
    <div
      className={classes.filter(Boolean).join(' ')}
      style={style}
      data-testid={`seat-${id}`}
      data-acting={acting}
    >
      <svg className="avatar" viewBox="0 0 40 40" aria-hidden="true">
        <circle cx="20" cy="20" r="19" fill={`hsl(${String(seat.seat * 57)} 25% 28%)`} />
        {seat.bot ? (
          <path d="M11 14h18v14H11zM19 8h2v6h-2zM15 19h3v3h-3zM22 19h3v3h-3z" fill="#ddd" />
        ) : (
          <path d="M20 9a7 7 0 1 1 0 14a7 7 0 0 1 0-14M8 35c2-13 22-13 24 0z" fill="#ddd" />
        )}
      </svg>
      {seat.connected === false && !out && (
        <span className="offline-mark" data-testid={`seat-offline-${id}`}>
          끊김
        </span>
      )}
      {seat.inHand && !seat.folded && (
        <span className="hole" data-testid={`seat-cards-${id}`}>
          {seat.cards ? (
            seat.cards.map((card) => <CardFace key={card} card={card} />)
          ) : (
            <>
              <CardBack />
              <CardBack />
            </>
          )}
        </span>
      )}
      <span className="plate">
        {status && (
          <span className="status" data-testid={`seat-status-${id}`}>
            {status}
          </span>
        )}
        <span className="name" data-testid={`seat-name-${id}`}>
          {seat.nickname}
          {me && ' (나)'}
        </span>
        <span className="stack" data-testid={`seat-stack-${id}`}>
          {seat.stack === null ? '' : money(seat.stack)}
        </span>
      </span>
      {turnMs !== null && <TimeBar seat={id} turnMs={turnMs} extraMs={extraMs ?? 0} />}
      {extraMs !== null && (
        <span className="extra-time" data-testid={`extra-time-${id}`} title="추가 시간">
          {Math.ceil(extraMs / 1000)}
        </span>
      )}
      {button && (
        <span className="dealer" data-testid="dealer-button" data-seat={id}>
          D
        </span>
      )}
      {seat.bet > 0 && (
        <span className="chip-bet" data-testid={`seat-bet-${id}`}>
          {money(seat.bet)}
        </span>
      )}
      {won > 0 && (
        <span className="won" data-testid={`seat-won-${id}`}>
          +{money(won)}
        </span>
      )}
    </div>
  );
}

/** 이름표 아래의 막대. 30초가 줄고, 다 쓰면 남은 추가 시간이 초록색으로 줄어든다. */
function TimeBar({ seat, turnMs, extraMs }: { seat: string; turnMs: number; extraMs: number }) {
  const extra = turnMs === 0;
  const left = extra ? extraMs : turnMs;
  return (
    <span
      className={extra ? 'time-bar extra' : 'time-bar'}
      data-testid={`time-bar-${seat}`}
      data-seconds={Math.ceil(left / 1000)}
    >
      <i style={{ width: `${((100 * left) / (extra ? EXTRA_MS : TURN_MS)).toFixed(1)}%` }} />
    </span>
  );
}
