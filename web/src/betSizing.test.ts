import { expect, test } from 'vitest';
import { presetAmount, type Preset, type Spot } from './betSizing';

const all = (spot: Spot) =>
  (['min', 'half', 'threeQuarter', 'pot', 'allIn'] as Preset[]).map((p) => presetAmount(p, spot));

test('콜할 것이 있으면 콜한 뒤의 팟에 비율을 곱해 콜 총액에 더한다', () => {
  const spot = { range: { min: 200, max: 3000 }, pot: 150, myBet: 50, callTo: 100 };

  expect(all(spot)).toEqual([200, 200, 250, 300, 3000]);
});

test('첫 베팅은 지금 팟에 비율을 곱한 값이다', () => {
  const spot = { range: { min: 100, max: 2900 }, pot: 300, myBet: 0, callTo: null };

  expect(all(spot)).toEqual([100, 150, 225, 300, 2900]);
});

test('콜할 것이 없는 빅 블라인드의 레이즈는 이미 낸 금액에 더한다', () => {
  const spot = { range: { min: 200, max: 3000 }, pot: 200, myBet: 100, callTo: null };

  expect(all(spot)).toEqual([200, 200, 250, 300, 3000]);
});

test('1보다 작은 끝수는 버린다', () => {
  const spot = { range: { min: 50, max: 3000 }, pot: 175, myBet: 0, callTo: null };

  expect(presetAmount('half', spot)).toBe(87);
  expect(presetAmount('threeQuarter', spot)).toBe(131);
});

test('최소보다 작으면 최소로, 스택보다 크면 올인으로 바꾼다', () => {
  expect(
    presetAmount('half', { range: { min: 100, max: 900 }, pot: 100, myBet: 0, callTo: null }),
  ).toBe(100);
  expect(
    presetAmount('pot', { range: { min: 400, max: 500 }, pot: 900, myBet: 0, callTo: 200 }),
  ).toBe(500);
});
