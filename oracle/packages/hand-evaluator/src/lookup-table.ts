import {
  type Card, RANK_COUNT, SUIT_COUNT,
  HandCategory, SCORE_BASE,
} from '@poker/shared';
import { evaluate5Cards } from './reference.js';

function popcount(n: number): number {
  n = n - ((n >> 1) & 0x55555555);
  n = (n & 0x33333333) + ((n >> 2) & 0x33333333);
  return (((n + (n >> 4)) & 0x0f0f0f0f) * 0x01010101) >> 24;
}

export function freqToKey(freq: number[]): number {
  let key = 0;
  for (let i = 12; i >= 0; i--) {
    key = key * 5 + freq[i];
  }
  return key;
}

const STRAIGHT_MASKS: [number, number][] = [
  [0b1_1111_0000_0000, 12], // A-K-Q-J-T
  [0b0_1111_1000_0000, 11], // K-Q-J-T-9
  [0b0_0111_1100_0000, 10], // Q-J-T-9-8
  [0b0_0011_1110_0000, 9],  // J-T-9-8-7
  [0b0_0001_1111_0000, 8],  // T-9-8-7-6
  [0b0_0000_1111_1000, 7],  // 9-8-7-6-5
  [0b0_0000_0111_1100, 6],  // 8-7-6-5-4
  [0b0_0000_0011_1110, 5],  // 7-6-5-4-3
  [0b0_0000_0001_1111, 4],  // 6-5-4-3-2
  [0b1_0000_0000_1111, 3],  // 5-4-3-2-A (wheel)
];

function evaluateFlushMask(mask: number): number {
  for (const [pattern, high] of STRAIGHT_MASKS) {
    if ((mask & pattern) === pattern) {
      if (high === 12) {
        return HandCategory.ROYAL_FLUSH * SCORE_BASE + high;
      }
      return HandCategory.STRAIGHT_FLUSH * SCORE_BASE + high;
    }
  }

  const top5: number[] = [];
  for (let r = 12; r >= 0 && top5.length < 5; r--) {
    if (mask & (1 << r)) top5.push(r);
  }

  return (
    HandCategory.FLUSH * SCORE_BASE +
    top5[0] * 28561 + top5[1] * 2197 + top5[2] * 169 + top5[3] * 13 + top5[4]
  );
}

export function generateFlushTable(): Int32Array {
  const table = new Int32Array(8192);

  for (let mask = 0; mask < 8192; mask++) {
    if (popcount(mask) >= 5) {
      table[mask] = evaluateFlushMask(mask);
    }
  }

  return table;
}

/**
 * 랭크 빈도 벡터를 실제 Card[] 배열로 변환한다.
 * 수트를 suitIdx % 4로 순환 배정하므로, 7장에서 동일 수트는 최대 ceil(7/4) = 2장.
 * 따라서 5장 이상 동일 수트(플러시)가 절대 발생하지 않는다.
 */
function freqToCards(freq: number[]): Card[] {
  const cards: Card[] = [];
  let suitIdx = 0;
  for (let rank = 0; rank < RANK_COUNT; rank++) {
    for (let i = 0; i < freq[rank]; i++) {
      const suit = suitIdx % SUIT_COUNT;
      cards.push(suit * RANK_COUNT + rank);
      suitIdx++;
    }
  }
  return cards;
}

function evaluateBest5of7(cards: Card[]): number {
  let best = 0;
  for (let skip1 = 0; skip1 < 7; skip1++) {
    for (let skip2 = skip1 + 1; skip2 < 7; skip2++) {
      const hand5: Card[] = [];
      for (let i = 0; i < 7; i++) {
        if (i !== skip1 && i !== skip2) hand5.push(cards[i]);
      }
      const score = evaluate5Cards(hand5);
      if (score > best) best = score;
    }
  }
  return best;
}

export function generateNonFlushTable(): Map<number, number> {
  const table = new Map<number, number>();
  const freq = new Array(RANK_COUNT).fill(0);

  function enumerate(rank: number, remaining: number): void {
    if (rank === RANK_COUNT) {
      if (remaining === 0) {
        const cards = freqToCards(freq);
        const score = evaluateBest5of7(cards);
        const key = freqToKey(freq);
        table.set(key, score);
      }
      return;
    }
    const maxCount = Math.min(remaining, 4);
    for (let count = 0; count <= maxCount; count++) {
      freq[rank] = count;
      enumerate(rank + 1, remaining - count);
    }
    freq[rank] = 0;
  }

  enumerate(0, 7);
  return table;
}
