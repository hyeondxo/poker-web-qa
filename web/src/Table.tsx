import { useEffect, useState } from 'react';
import { ActionBar, type Actions } from './ActionBar';
import { ActionLog } from './ActionLog';
import { CardFace } from './Card';
import { chips, clock, money as format, type Unit } from './format';
import { Result } from './Result';
import { SeatBox } from './SeatBox';
import { navigate } from './route';
import { seatPositions } from './seats';
import type { GameState } from './types';

/** 상태를 받은 뒤 흐른 시간. 끝났거나 멈췄거나 중단된 판의 시간은 가지 않는다. */
function useElapsed(state: GameState, receivedAt: number): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => {
      setNow(Date.now());
    }, 250);
    return () => {
      clearInterval(timer);
    };
  }, []);
  const stopped = state.finished || state.paused || state.aborted;
  return stopped ? 0 : Math.max(0, now - receivedAt);
}

function LevelInfo({ state, elapsed }: { state: GameState; elapsed: number }) {
  const { level } = state;
  if (!level) return null;
  // 중단된 판은 순위가 없으므로 끝난 핸드에 칩이 없는 자리를 탈락으로 센다.
  const busted = (s: GameState['seats'][number]) =>
    state.ranks[String(s.seat)] !== undefined ||
    (s.stack === 0 && (!s.inHand || state.hand?.over === true));
  const alive = state.seats.filter((s) => !busted(s)).length;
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
  const elapsed = useElapsed(state, receivedAt);
  const [unit, setUnit] = useState<Unit>('chips');
  const { hand } = state;
  if (!hand) return null;
  const money = (amount: number) => format(amount, unit, hand.bigBlind);
  // 차례인 사람의 남은 30초와 추가 시간. 봇의 차례는 서버가 시간을 주지 않는다.
  const turnLeft =
    hand.turnRemainingMs === null ? null : Math.max(0, hand.turnRemainingMs - elapsed);
  const overtime =
    hand.turnRemainingMs === null ? 0 : Math.max(0, elapsed - hand.turnRemainingMs);
  const winnings = new Map<number, number>();
  for (const event of hand.events) {
    if (event.type !== 'award') continue;
    for (const winner of event.winners) {
      winnings.set(winner.seat, (winnings.get(winner.seat) ?? 0) + winner.amount);
    }
  }
  return (
    <main className="table-screen" data-testid="table" data-hand={hand.number} data-turn={hand.turn}>
      <div className="info left">
        <span data-testid="hand-number">현재 핸드 #{hand.number}</span>
        {hand.number > 1 && (
          <span data-testid="previous-hand-number">이전 핸드 #{hand.number - 1}</span>
        )}
        <button
          type="button"
          className="quit"
          data-testid="unit-toggle"
          aria-pressed={unit === 'bb'}
          onClick={() => {
            setUnit(unit === 'chips' ? 'bb' : 'chips');
          }}
        >
          표시: {unit === 'chips' ? '칩' : 'BB'}
        </button>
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
      <LevelInfo state={state} elapsed={elapsed} />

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
            합계 {money(hand.pot)}
          </span>
          {hand.pots.length > 1 && (
            <span className="pots" data-testid="side-pots">
              {hand.pots.map((pot, index) => (
                <span key={index} data-testid={`pot-${String(index)}`}>
                  {index === 0 ? '메인' : `사이드 ${String(index)}`} {money(pot.amount)}
                </span>
              ))}
            </span>
          )}
        </div>
        {seatPositions(state.seats, state.you).map(({ seat, style }) => {
          const acting = hand.toAct === seat.seat;
          const rank = state.ranks[String(seat.seat)];
          const extraMs =
            seat.extraMs === null ? null : Math.max(0, seat.extraMs - (acting ? overtime : 0));
          return (
            <SeatBox
              key={seat.seat}
              seat={seat}
              style={style}
              me={seat.seat === state.you}
              acting={acting}
              button={hand.button === seat.seat}
              rank={rank}
              won={hand.over ? (winnings.get(seat.seat) ?? 0) : 0}
            handOver={hand.over}
            money={money}
              turnMs={acting && seat.extraMs !== null ? turnLeft : null}
              // 추가 시간의 원은 내 자리와, 30초를 다 써서 추가 시간을 쓰는 자리에만 둔다.
              extraMs={
                !state.finished &&
              !state.aborted &&
              rank === undefined &&
              seat.stack !== 0 &&
              (seat.seat === state.you || (acting && turnLeft === 0))
                  ? extraMs
                  : null
              }
            />
          );
        })}
      </div>

      <div className="bottom">
        <ActionLog state={state} money={money} />
        {state.finished || state.aborted ? (
          <Result state={state} />
        ) : (
          <div className="controls">
            {state.paused && (
              <p className="paused" role="status" data-testid="paused">
                접속한 사람이 없어 멈췄습니다
              </p>
            )}
            <ActionBar
              state={state}
              receivedAt={receivedAt}
              rejection={rejection}
              send={send}
              money={money}
            />
          </div>
        )}
      </div>
    </main>
  );
}
