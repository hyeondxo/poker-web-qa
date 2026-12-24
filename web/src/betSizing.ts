// 비율 버튼의 금액(설계서 5절). 화면에서 금액을 계산하는 곳은 여기 하나다.
import type { AmountRange } from './types';

export type Preset = 'min' | 'half' | 'threeQuarter' | 'pot' | 'allIn';

export interface Spot {
  /** 서버가 준 벳이나 레이즈의 범위. 금액은 이번 라운드의 총액 */
  range: AmountRange;
  /** 서버가 준 팟. 이번 라운드에 낸 칩을 포함한다. */
  pot: number;
  /** 내가 이번 라운드에 이미 낸 금액 */
  myBet: number;
  /** 서버가 준, 콜했을 때의 총액. 콜할 것이 없으면 null */
  callTo: number | null;
}

export const clamp = (amount: number, range: AmountRange): number =>
  Math.min(range.max, Math.max(range.min, amount));

/**
 * 1/2·3/4·팟은 "콜한 뒤의 팟"에 비율을 곱해, 콜했을 때 그 라운드에 낸 총액에 더한 값이다.
 * 1보다 작은 끝수는 버리고, 범위를 벗어나면 최소나 올인으로 바꾼다.
 */
export function presetAmount(preset: Preset, { range, pot, myBet, callTo }: Spot): number {
  if (preset === 'min') return range.min;
  if (preset === 'allIn') return range.max;
  const ratio = preset === 'half' ? 0.5 : preset === 'threeQuarter' ? 0.75 : 1;
  const afterCall = callTo ?? myBet;
  const potAfterCall = pot + (afterCall - myBet);
  return clamp(afterCall + Math.floor(potAfterCall * ratio), range);
}
