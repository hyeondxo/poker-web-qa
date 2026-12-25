import type { GameState } from './types';

/**
 * 결과 화면. 마지막 핸드의 카드와 분배가 가려지지 않게 테이블 아래, 행동 버튼의 자리에 둔다.
 * 끝났으면 1위부터 순위를, 중단됐으면 순위 없이 참가자를 보인다(R22, ON11).
 */
export function Result({ state }: { state: GameState }) {
  const rankOf = (seat: number) => (state.aborted ? undefined : state.ranks[String(seat)]);
  const rows = [...state.seats].sort(
    (a, b) => (rankOf(a.seat) ?? 0) - (rankOf(b.seat) ?? 0) || a.seat - b.seat,
  );
  const label = (seat: number) => {
    const rank = rankOf(seat);
    if (rank === undefined) return null;
    const shared = state.seats.filter((s) => rankOf(s.seat) === rank).length > 1;
    return `${shared ? '공동 ' : ''}${String(rank)}위`;
  };
  const champion = state.seats.find((s) => rankOf(s.seat) === 1);
  return (
    <section className="result" data-testid={state.aborted ? 'aborted' : 'finished'}>
      <h2>{state.aborted ? '중단됨' : `${champion?.nickname ?? ''} 우승`}</h2>
      {state.aborted && <p>30분 동안 접속한 사람이 없어 순위 없이 끝났습니다.</p>}
      <ol>
        {rows.map(({ seat, nickname }) => (
          <li
            key={seat}
            className={seat === state.you ? 'me' : undefined}
            data-testid={`result-row-${String(seat)}`}
            data-rank={rankOf(seat)}
          >
            {label(seat) && <b>{label(seat)}</b>}
            <span>
              {nickname}
              {seat === state.you && ' (나)'}
            </span>
          </li>
        ))}
      </ol>
      <a href="/" data-testid="new-tournament">
        새 토너먼트
      </a>
    </section>
  );
}
