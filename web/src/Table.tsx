import { useEffect, useState } from 'react';
import { ActionBar, type Actions } from './ActionBar';
import { CardFace } from './Card';
import { chips, clock } from './format';
import { SeatBox } from './SeatBox';
import { navigate } from './route';
import { seatPositions } from './seats';
import type { GameState } from './types';

function LevelInfo({ state, receivedAt }: { state: GameState; receivedAt: number }) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => {
      setNow(Date.now());
    }, 250);
    return () => {
      clearInterval(timer);
    };
  }, []);
  const { level } = state;
  if (!level) return null;
  const stopped = state.finished || state.paused || state.aborted;
  const elapsed = stopped ? 0 : Math.max(0, now - receivedAt);
  const alive = state.seats.filter((s) => state.ranks[String(s.seat)] === undefined).length;
  // 끝난 토너먼트는 1위도 순위가 있으므로 1명이 남은 것으로 센다.
  const left = state.finished ? 1 : alive;
  return (
    <dl className="info right">
      <div>
        <dt>레벨 {level.number}</dt>
        <dd data-testid="blinds">
          {chips(level.smallBlind)} / {chips(level.bigBlind)}
        </dd>
      </div>
      <div>
        <dt data-testid="next-blinds">
          {level.next
            ? `다음 ${chips(level.next.smallBlind)}/${chips(level.next.bigBlind)}`
            : '마지막 레벨'}
        </dt>
        <dd data-testid="level-time">{level.next ? clock(level.remainingMs - elapsed) : '-'}</dd>
      </div>
      <div>
        <dt>남은 인원</dt>
        <dd data-testid="players-left">
          {left} / {state.seats.length}
        </dd>
      </div>
    </dl>
  );
}

export function Table({ state, receivedAt, rejection, send }: Actions & { state: GameState }) {
  const { hand } = state;
  if (!hand) return null;
  const winnings = new Map<number, number>();
  for (const event of hand.events) {
    if (event.type !== 'award') continue;
    for (const winner of event.winners) {
      winnings.set(winner.seat, (winnings.get(winner.seat) ?? 0) + winner.amount);
    }
  }
  const champion = state.seats.find((s) => state.ranks[String(s.seat)] === 1);
  return (
    <main className="table-screen" data-testid="table" data-hand={hand.number} data-turn={hand.turn}>
      <div className="info left">
        <span data-testid="hand-number">현재 핸드 #{hand.number}</span>
        {hand.number > 1 && (
          <span data-testid="previous-hand-number">이전 핸드 #{hand.number - 1}</span>
        )}
        {!state.finished && !state.aborted && (
          <button
            type="button"
            className="quit"
            data-testid="table-leave"
            onClick={() => {
              send({ type: 'leave' });
              navigate('/');
            }}
          >
            나가기
          </button>
        )}
      </div>
      <LevelInfo state={state} receivedAt={receivedAt} />

      <div className="felt">
        <div className="oval">
          <span className="brand">POKER WEB QA</span>
          <div className="board" data-testid="board">
            {[0, 1, 2, 3, 4].map((index) => {
              const card = hand.board[index];
              return card ? (
                <CardFace key={card} card={card} testId={`board-card-${String(index)}`} />
              ) : (
                <span key={index} className="card slot" />
              );
            })}
          </div>
          <span className="pot" data-testid="pot">
            합계 {chips(hand.pot)}
          </span>
          {hand.pots.length > 1 && (
            <span className="pots" data-testid="side-pots">
              {hand.pots.map((pot, index) => (
                <span key={index} data-testid={`pot-${String(index)}`}>
                  {index === 0 ? '메인' : `사이드 ${String(index)}`} {chips(pot.amount)}
                </span>
              ))}
            </span>
          )}
          {state.paused && (
            <div className="finished" data-testid="paused">
              <b>접속한 사람이 없어 멈췄습니다</b>
            </div>
          )}
          {state.aborted && (
            <div className="finished" data-testid="aborted">
              <b>중단됨</b>
              <a href="/" data-testid="new-tournament">
                새 토너먼트
              </a>
            </div>
          )}
          {state.finished && champion && (
            <div className="finished" data-testid="finished">
              <b>{champion.nickname} 우승</b>
              <a href="/" data-testid="new-tournament">
                새 토너먼트
              </a>
            </div>
          )}
        </div>
        {seatPositions(state.seats, state.you).map(({ seat, style }) => (
          <SeatBox
            key={seat.seat}
            seat={seat}
            style={style}
            me={seat.seat === state.you}
            acting={hand.toAct === seat.seat}
            button={hand.button === seat.seat}
            rank={state.ranks[String(seat.seat)]}
            won={hand.over ? (winnings.get(seat.seat) ?? 0) : 0}
          />
        ))}
      </div>

      <ActionBar
        state={state}
        receivedAt={receivedAt}
        rejection={rejection}
        send={send}
      />
    </main>
  );
}
