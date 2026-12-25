import type { CSSProperties } from 'react';
import { CardBack, CardFace } from './Card';
import { chips } from './format';
import type { Seat } from './types';

interface Props {
  seat: Seat;
  style: CSSProperties;
  me: boolean;
  acting: boolean;
  button: boolean;
  rank: number | undefined;
  won: number;
}

/** 자리 하나: 아바타, 카드, 이름표, 그 앞의 칩 */
export function SeatBox({ seat, style, me, acting, button, rank, won }: Props) {
  const id = String(seat.seat);
  // 순위가 정해졌으면 마지막 핸드에 카드를 받았어도 탈락한 자리다.
  const out = seat.stack === 0 && (!seat.inHand || rank !== undefined);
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
          {seat.stack === null ? '' : chips(seat.stack)}
        </span>
      </span>
      {button && (
        <span className="dealer" data-testid="dealer-button" data-seat={id}>
          D
        </span>
      )}
      {seat.bet > 0 && (
        <span className="chip-bet" data-testid={`seat-bet-${id}`}>
          {chips(seat.bet)}
        </span>
      )}
      {won > 0 && (
        <span className="won" data-testid={`seat-won-${id}`}>
          +{chips(won)}
        </span>
      )}
    </div>
  );
}
