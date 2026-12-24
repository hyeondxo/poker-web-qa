import { describe, test, expect, beforeAll } from 'vitest';
import { LookupTableEvaluator } from '../src/evaluator.js';
import { evaluate7Cards } from '../src/reference.js';
import { Deck } from '../src/deck.js';
import {
  Suit, Rank, toCard,
  HandCategory,
  type HandEvaluator,
} from '@poker/shared';

function c(suit: Suit, rank: Rank) {
  return toCard(suit, rank);
}

let evaluator: LookupTableEvaluator;

beforeAll(() => {
  evaluator = LookupTableEvaluator.create();
});

describe('LookupTableEvaluator — 족보 판정', () => {
  test('로열 플러시', () => {
    const result = evaluator.evaluate([
      c(Suit.SPADE, Rank.ACE), c(Suit.SPADE, Rank.KING),
      c(Suit.SPADE, Rank.QUEEN), c(Suit.SPADE, Rank.JACK), c(Suit.SPADE, Rank.TEN),
      c(Suit.HEART, Rank.TWO), c(Suit.DIAMOND, Rank.THREE),
    ]);
    expect(result.category).toBe(HandCategory.ROYAL_FLUSH);
  });

  test('스트레이트 플러시 (9-high)', () => {
    const result = evaluator.evaluate([
      c(Suit.HEART, Rank.FIVE), c(Suit.HEART, Rank.SIX),
      c(Suit.HEART, Rank.SEVEN), c(Suit.HEART, Rank.EIGHT), c(Suit.HEART, Rank.NINE),
      c(Suit.SPADE, Rank.KING), c(Suit.DIAMOND, Rank.TWO),
    ]);
    expect(result.category).toBe(HandCategory.STRAIGHT_FLUSH);
  });

  test('포카드', () => {
    const result = evaluator.evaluate([
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.ACE),
      c(Suit.DIAMOND, Rank.ACE), c(Suit.CLUB, Rank.ACE),
      c(Suit.SPADE, Rank.KING), c(Suit.HEART, Rank.QUEEN), c(Suit.DIAMOND, Rank.JACK),
    ]);
    expect(result.category).toBe(HandCategory.FOUR_OF_A_KIND);
  });

  test('풀하우스', () => {
    const result = evaluator.evaluate([
      c(Suit.SPADE, Rank.KING), c(Suit.HEART, Rank.KING), c(Suit.DIAMOND, Rank.KING),
      c(Suit.CLUB, Rank.SEVEN), c(Suit.SPADE, Rank.SEVEN),
      c(Suit.HEART, Rank.TWO), c(Suit.DIAMOND, Rank.THREE),
    ]);
    expect(result.category).toBe(HandCategory.FULL_HOUSE);
  });

  test('플러시', () => {
    const result = evaluator.evaluate([
      c(Suit.SPADE, Rank.ACE), c(Suit.SPADE, Rank.JACK),
      c(Suit.SPADE, Rank.EIGHT), c(Suit.SPADE, Rank.FIVE), c(Suit.SPADE, Rank.TWO),
      c(Suit.HEART, Rank.KING), c(Suit.DIAMOND, Rank.THREE),
    ]);
    expect(result.category).toBe(HandCategory.FLUSH);
  });

  test('스트레이트', () => {
    const result = evaluator.evaluate([
      c(Suit.SPADE, Rank.NINE), c(Suit.HEART, Rank.EIGHT),
      c(Suit.DIAMOND, Rank.SEVEN), c(Suit.CLUB, Rank.SIX), c(Suit.SPADE, Rank.FIVE),
      c(Suit.HEART, Rank.TWO), c(Suit.DIAMOND, Rank.THREE),
    ]);
    expect(result.category).toBe(HandCategory.STRAIGHT);
  });

  test('하이카드', () => {
    const result = evaluator.evaluate([
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.KING),
      c(Suit.DIAMOND, Rank.QUEEN), c(Suit.CLUB, Rank.JACK), c(Suit.SPADE, Rank.NINE),
      c(Suit.HEART, Rank.FOUR), c(Suit.DIAMOND, Rank.TWO),
    ]);
    expect(result.category).toBe(HandCategory.HIGH_CARD);
  });
});

describe('LookupTableEvaluator — 교차 검증', () => {
  test('랜덤 10,000핸드: 참조 평가기와 결과 일치', () => {
    const deck = new Deck();
    let mismatches = 0;

    for (let i = 0; i < 10_000; i++) {
      deck.shuffle();
      const cards = [];
      for (let j = 0; j < 7; j++) cards.push(deck.draw());

      const lookupResult = evaluator.evaluate(cards);
      const referenceScore = evaluate7Cards(cards);

      if (lookupResult.score !== referenceScore) {
        mismatches++;
      }
    }

    expect(mismatches).toBe(0);
  });
});

describe('LookupTableEvaluator — 핸드 비교', () => {
  test('플러시 > 스트레이트', () => {
    const flush = evaluator.evaluate([
      c(Suit.SPADE, Rank.ACE), c(Suit.SPADE, Rank.JACK),
      c(Suit.SPADE, Rank.EIGHT), c(Suit.SPADE, Rank.FIVE), c(Suit.SPADE, Rank.TWO),
      c(Suit.HEART, Rank.THREE), c(Suit.DIAMOND, Rank.FOUR),
    ]);
    const straight = evaluator.evaluate([
      c(Suit.SPADE, Rank.NINE), c(Suit.HEART, Rank.EIGHT),
      c(Suit.DIAMOND, Rank.SEVEN), c(Suit.CLUB, Rank.SIX), c(Suit.SPADE, Rank.FIVE),
      c(Suit.HEART, Rank.TWO), c(Suit.DIAMOND, Rank.THREE),
    ]);
    expect(flush.score).toBeGreaterThan(straight.score);
  });

  test('같은 원페어 키커 비교', () => {
    const aaK = evaluator.evaluate([
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.ACE),
      c(Suit.DIAMOND, Rank.KING), c(Suit.CLUB, Rank.SEVEN), c(Suit.SPADE, Rank.THREE),
      c(Suit.HEART, Rank.FOUR), c(Suit.DIAMOND, Rank.TWO),
    ]);
    const aaQ = evaluator.evaluate([
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.ACE),
      c(Suit.DIAMOND, Rank.QUEEN), c(Suit.CLUB, Rank.SEVEN), c(Suit.SPADE, Rank.THREE),
      c(Suit.HEART, Rank.FOUR), c(Suit.DIAMOND, Rank.TWO),
    ]);
    expect(aaK.score).toBeGreaterThan(aaQ.score);
  });

  test('7장이 아니면 에러', () => {
    expect(() => evaluator.evaluate([0, 1, 2])).toThrow();
  });
});
