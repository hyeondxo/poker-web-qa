import { useEffect, useRef, useState } from 'react';
import { cardText, type Money } from './format';
import type { GameState, HandEvent } from './types';

const streets: Partial<Record<string, string>> = { flop: '플랍', turn: '턴', river: '리버' };
const autos = { timeout: ' (시간 초과)', away: ' (자리 비움)' };

/** 사건 하나를 기록의 줄로. 공개는 자리마다 한 줄이고, 끝(`end`)은 적지 않는다. */
function lines(event: HandEvent, name: (seat: number) => string, money: Money): string[] {
  const cards = (held: string[]) => `[${held.map(cardText).join(' ')}]`;
  switch (event.type) {
    case 'blind':
      return [
        `${name(event.seat)}: ${event.blind === 'small' ? '스몰' : '빅'} 블라인드 ${money(event.amount)}`,
      ];
    case 'action': {
      const word =
        event.action === 'fold'
          ? '폴드'
          : event.action === 'check'
            ? '체크'
            : event.action === 'call'
              ? `콜 ${money(event.paid)}`
              : `${event.action === 'bet' ? '벳' : '레이즈'} ${money(event.amount)}`;
      return [`${name(event.seat)}: ${word}${event.auto ? autos[event.auto] : ''}`];
    }
    case 'street':
      return [`${streets[event.street] ?? event.street} ${cards(event.cards)}`];
    case 'refund':
      return [`${name(event.seat)}: ${money(event.amount)} 돌려받음`];
    case 'reveal':
      return event.hands.map((h) => `${name(h.seat)}: ${cards(h.cards)} 공개`);
    case 'show':
      return [`${name(event.seat)}: ${cards(event.cards)} 공개`];
    case 'muck':
      return [`${name(event.seat)}: 패를 버림`];
    case 'award': {
      const pot = event.pot === 0 ? '팟' : `사이드 ${String(event.pot)}`;
      return event.winners.map((w) => `${name(w.seat)}: ${pot}에서 ${money(w.amount)} 획득`);
    }
    case 'end':
      return [];
  }
}

/** 지금 핸드의 행동 기록. 상태에 든 사건만 그리므로 건너뛴 핸드가 있어도 틀린 내용이 남지 않는다. */
export function ActionLog({ state, money }: { state: GameState; money: Money }) {
  const list = useRef<HTMLOListElement>(null);
  // 좁은 화면에서는 접어 둔다. 넓은 화면은 이 값과 관계없이 늘 보인다(styles.scss).
  const [open, setOpen] = useState(false);
  const events = state.hand?.events ?? [];
  useEffect(() => {
    if (list.current) list.current.scrollTop = list.current.scrollHeight;
  }, [events.length, open]);
  if (!state.hand) return null;
  const name = (seat: number) =>
    state.seats.find((s) => s.seat === seat)?.nickname ?? `${String(seat)}번`;
  return (
    <section
      className={open ? 'log open' : 'log'}
      data-testid="action-log"
      data-hand={state.hand.number}
    >
      <h2>
        <button
          type="button"
          data-testid="action-log-toggle"
          aria-expanded={open}
          onClick={() => {
            setOpen(!open);
          }}
        >
          핸드 #{state.hand.number} 기록
        </button>
      </h2>
      <ol ref={list}>
        {events.flatMap((event, index) =>
          lines(event, name, money).map((line, part) => (
            <li key={`${String(index)}-${String(part)}`}>{line}</li>
          )),
        )}
      </ol>
    </section>
  );
}
