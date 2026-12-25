import { useEffect, useState } from 'react';
import type { GameState } from './types';

// 내 차례 전에 골라 두는 행동. 금액은 서버가 준 `toCall`만 쓴다.
export type Choice = 'fold' | 'checkFold' | 'call';

interface Picked {
  choice: Choice;
  /** 고를 때의 핸드와 스트리트. 바뀌면 풀린다. */
  at: string;
  /** 고를 때의 콜 금액. "콜"은 이 값이 바뀌면 풀린다. */
  amount: number;
}

export interface PreActionProps {
  selected: Choice | null;
  /** 더 낼 금액 */
  call: number;
  pick: (choice: Choice | null) => void;
}

/**
 * 미리 고른 행동을 들고 있다가 내 차례가 오면 보낸다. 고를 수 있는 때에만 버튼의 값을 돌려준다.
 * "폴드"와 "체크/폴드"는 체크할 수 있으면 체크한다(R11).
 */
export function usePreAction(
  state: GameState,
  sent: boolean,
  act: (action: string) => void,
): PreActionProps | null {
  const [picked, setPicked] = useState<Picked | null>(null);
  const { hand } = state;
  const me = state.seats.find((s) => s.seat === state.you);
  const legal = hand?.legal ?? null;
  const at = hand ? `${String(hand.number)}:${hand.street}` : '';
  const call = legal
    ? legal.callTo === null
      ? 0
      : legal.callTo - (me?.bet ?? 0)
    : (hand?.toCall ?? null);
  const blocked = state.paused || state.aborted || state.finished || (me?.away ?? false);
  const stale =
    picked !== null &&
    (picked.at !== at ||
      blocked ||
      (picked.choice === 'call' && call !== null && call !== picked.amount) ||
      // 보냈으면 다 쓴 것이다.
      (legal !== null && sent));
  if (stale) setPicked(null);

  const due = !stale && !sent && legal !== null ? picked : null;
  useEffect(() => {
    if (!due || !legal) return;
    if (due.choice === 'call') act('call');
    else act(legal.check ? 'check' : 'fold');
  });

  if (!hand || legal || blocked || hand.over || hand.toCall === null) return null;
  return {
    selected: stale ? null : (picked?.choice ?? null),
    call: hand.toCall,
    pick: (choice) => {
      setPicked(choice === null ? null : { choice, at, amount: hand.toCall ?? 0 });
    },
  };
}
