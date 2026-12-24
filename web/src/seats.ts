import type { CSSProperties } from 'react';
import type { Seat } from './types';

/** 내 자리를 아래 가운데에 두고, 자리 번호 순서대로 시계 방향에 고르게 놓는다. */
export function seatPositions(seats: Seat[], you: number): { seat: Seat; style: CSSProperties }[] {
  const mine = Math.max(
    0,
    seats.findIndex((s) => s.seat === you),
  );
  const ordered = [...seats.slice(mine), ...seats.slice(0, mine)];
  return ordered.map((seat, index) => {
    const angle = Math.PI / 2 + (index * 2 * Math.PI) / ordered.length;
    const x = Math.cos(angle);
    const y = Math.sin(angle);
    const style = {
      left: `${(50 + 40 * x).toFixed(2)}%`,
      top: `${(50 + 36 * y).toFixed(2)}%`,
      // 칩과 버튼이 놓일 테이블 가운데 쪽
      '--in-x': (-x).toFixed(3),
      '--in-y': (-y).toFixed(3),
      // 딜러 버튼은 카드를 가리지 않게 자리의 옆(가운데 쪽, 위아래 자리는 왼쪽)에 둔다.
      '--side': Math.abs(x) < 0.2 || x > 0 ? '-1' : '1',
    } as CSSProperties;
    return { seat, style };
  });
}
