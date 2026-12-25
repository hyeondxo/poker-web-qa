export const chips = (amount: number): string => amount.toLocaleString('en-US');

export type Unit = 'chips' | 'bb';
export type Money = (amount: number) => string;

/**
 * 고른 단위로 금액을 적는다. 반올림하는 곳은 여기 하나다. BB는 소수 첫째 자리까지 반올림하고 정수면 소수점이 없다.
 * 입력과 서버로 보내는 값은 늘 칩이다.
 */
export function money(amount: number, unit: Unit, bigBlind: number): string {
  return unit === 'chips' ? chips(amount) : `${chips(Math.round((amount * 10) / bigBlind) / 10)}BB`;
}

/** 남은 시간을 `분:초`로. 1초 미만은 올려서 0:00이 되는 순간이 레벨이 끝나는 때가 되게 한다. */
export function clock(millis: number): string {
  const seconds = Math.max(0, Math.ceil(millis / 1000));
  return `${String(Math.floor(seconds / 60))}:${String(seconds % 60).padStart(2, '0')}`;
}

const symbols: Partial<Record<string, string>> = { s: '♠', h: '♥', d: '♦', c: '♣' };

/** `Td`를 `10♦`처럼. 행동 기록에 적는 카드 */
export function cardText(card: string): string {
  const rank = card.slice(0, -1);
  return `${rank === 'T' ? '10' : rank}${symbols[card.slice(-1)] ?? card.slice(-1)}`;
}
