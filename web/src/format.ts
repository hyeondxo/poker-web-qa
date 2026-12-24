export const chips = (amount: number): string => amount.toLocaleString('en-US');

/** 남은 시간을 `분:초`로. 1초 미만은 올려서 0:00이 되는 순간이 레벨이 끝나는 때가 되게 한다. */
export function clock(millis: number): string {
  const seconds = Math.max(0, Math.ceil(millis / 1000));
  return `${String(Math.floor(seconds / 60))}:${String(seconds % 60).padStart(2, '0')}`;
}
