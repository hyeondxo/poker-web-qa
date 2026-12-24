import { describe, test, expect } from 'vitest';
import { generateFlushTable, generateNonFlushTable, freqToKey } from '../src/lookup-table.js';
import { Rank, HandCategory, SCORE_BASE } from '@poker/shared';

function getCategory(score: number): HandCategory {
  return (score / SCORE_BASE) | 0;
}

describe('generateFlushTable', () => {
  test('테이블이 Int32Array(8192)이다', () => {
    const table = generateFlushTable();
    expect(table).toBeInstanceOf(Int32Array);
    expect(table.length).toBe(8192);
  });

  test('5비트 세트: A-K-Q-J-9 플러시', () => {
    const table = generateFlushTable();
    const mask = (1 << 12) | (1 << 11) | (1 << 10) | (1 << 9) | (1 << 7);
    expect(getCategory(table[mask])).toBe(HandCategory.FLUSH);
  });

  test('로열 플러시: A-K-Q-J-T', () => {
    const table = generateFlushTable();
    const mask = (1 << 12) | (1 << 11) | (1 << 10) | (1 << 9) | (1 << 8);
    expect(getCategory(table[mask])).toBe(HandCategory.ROYAL_FLUSH);
  });

  test('스틸 휠 (A-2-3-4-5 스트레이트 플러시)', () => {
    const table = generateFlushTable();
    const mask = (1 << 12) | (1 << 0) | (1 << 1) | (1 << 2) | (1 << 3);
    expect(getCategory(table[mask])).toBe(HandCategory.STRAIGHT_FLUSH);
  });

  test('6장 플러시에서 스트레이트 플러시 포함 시 SF 반환', () => {
    const table = generateFlushTable();
    const mask = (1 << 3) | (1 << 4) | (1 << 5) | (1 << 6) | (1 << 7) | (1 << 11);
    expect(getCategory(table[mask])).toBe(HandCategory.STRAIGHT_FLUSH);
  });
});

describe('generateNonFlushTable', () => {
  test('테이블에 약 49,000+ 엔트리가 있다', () => {
    const table = generateNonFlushTable();
    expect(table.size).toBeGreaterThan(49000);
    expect(table.size).toBeLessThan(50000);
  });

  test('AAAA+K+Q+J = 포카드', () => {
    const table = generateNonFlushTable();
    const freq = new Array(13).fill(0);
    freq[Rank.ACE] = 4;
    freq[Rank.KING] = 1;
    freq[Rank.QUEEN] = 1;
    freq[Rank.JACK] = 1;
    const key = freqToKey(freq);
    expect(getCategory(table.get(key)!)).toBe(HandCategory.FOUR_OF_A_KIND);
  });

  test('KKK+77+23 = 풀하우스', () => {
    const table = generateNonFlushTable();
    const freq = new Array(13).fill(0);
    freq[Rank.KING] = 3;
    freq[Rank.SEVEN] = 2;
    freq[Rank.TWO] = 1;
    freq[Rank.THREE] = 1;
    const key = freqToKey(freq);
    expect(getCategory(table.get(key)!)).toBe(HandCategory.FULL_HOUSE);
  });
});
