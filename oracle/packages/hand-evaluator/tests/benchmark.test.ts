import { describe, test, expect, beforeAll } from 'vitest';
import { LookupTableEvaluator } from '../src/evaluator.js';
import { Deck } from '../src/deck.js';
import type { Card } from '@poker/shared';

let evaluator: LookupTableEvaluator;

beforeAll(() => {
  evaluator = LookupTableEvaluator.create();
});

describe('벤치마크', () => {
  test('랜덤 핸드 1,000,000건 평가 — 목표: 3초 이내', () => {
    const deck = new Deck();
    const hands: Card[][] = [];
    for (let i = 0; i < 1_000_000; i++) {
      deck.shuffle();
      const hand: Card[] = [];
      for (let j = 0; j < 7; j++) hand.push(deck.draw());
      hands.push(hand);
    }

    const start = performance.now();
    for (let i = 0; i < 1_000_000; i++) {
      evaluator.evaluate(hands[i]);
    }
    const elapsed = performance.now() - start;

    const perSecond = Math.round(1_000_000 / (elapsed / 1000));
    console.log(`1M 핸드 평가: ${elapsed.toFixed(0)}ms (${perSecond.toLocaleString()} hands/sec)`);

    expect(elapsed).toBeLessThan(3000);
  });

  test('테이블 생성 시간 — 목표: 30초 이내', () => {
    const start = performance.now();
    const evaluator2 = LookupTableEvaluator.create();
    const elapsed = performance.now() - start;

    console.log(`테이블 생성: ${elapsed.toFixed(0)}ms`);

    expect(elapsed).toBeLessThan(30000);
    const result = evaluator2.evaluate([0, 1, 2, 3, 4, 5, 6]);
    expect(result.score).toBeGreaterThan(0);
  });
});
