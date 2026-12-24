import { describe, test, expect } from 'vitest';
import { evaluate5Cards, evaluate7Cards } from '../src/reference.js';
import { Suit, Rank, toCard, HandCategory, SCORE_BASE } from '@poker/shared';

function c(suit: Suit, rank: Rank) {
  return toCard(suit, rank);
}

function getCategory(score: number): HandCategory {
  return (score / SCORE_BASE) | 0;
}

describe('evaluate5Cards', () => {
  test('로열 플러시: A♠ K♠ Q♠ J♠ T♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.ACE), c(Suit.SPADE, Rank.KING),
      c(Suit.SPADE, Rank.QUEEN), c(Suit.SPADE, Rank.JACK), c(Suit.SPADE, Rank.TEN),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.ROYAL_FLUSH);
  });

  test('스트레이트 플러시: 9♥ 8♥ 7♥ 6♥ 5♥', () => {
    const cards = [
      c(Suit.HEART, Rank.NINE), c(Suit.HEART, Rank.EIGHT),
      c(Suit.HEART, Rank.SEVEN), c(Suit.HEART, Rank.SIX), c(Suit.HEART, Rank.FIVE),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.STRAIGHT_FLUSH);
  });

  test('에이스 로우 스트레이트 플러시 (스틸 휠): A♦ 2♦ 3♦ 4♦ 5♦', () => {
    const cards = [
      c(Suit.DIAMOND, Rank.ACE), c(Suit.DIAMOND, Rank.TWO),
      c(Suit.DIAMOND, Rank.THREE), c(Suit.DIAMOND, Rank.FOUR), c(Suit.DIAMOND, Rank.FIVE),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.STRAIGHT_FLUSH);
  });

  test('포카드: A♠ A♥ A♦ A♣ K♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.ACE),
      c(Suit.DIAMOND, Rank.ACE), c(Suit.CLUB, Rank.ACE), c(Suit.SPADE, Rank.KING),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.FOUR_OF_A_KIND);
  });

  test('풀하우스: K♠ K♥ K♦ 7♣ 7♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.KING), c(Suit.HEART, Rank.KING),
      c(Suit.DIAMOND, Rank.KING), c(Suit.CLUB, Rank.SEVEN), c(Suit.SPADE, Rank.SEVEN),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.FULL_HOUSE);
  });

  test('플러시: A♠ J♠ 8♠ 5♠ 2♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.ACE), c(Suit.SPADE, Rank.JACK),
      c(Suit.SPADE, Rank.EIGHT), c(Suit.SPADE, Rank.FIVE), c(Suit.SPADE, Rank.TWO),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.FLUSH);
  });

  test('스트레이트: 9♠ 8♥ 7♦ 6♣ 5♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.NINE), c(Suit.HEART, Rank.EIGHT),
      c(Suit.DIAMOND, Rank.SEVEN), c(Suit.CLUB, Rank.SIX), c(Suit.SPADE, Rank.FIVE),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.STRAIGHT);
  });

  test('에이스 로우 스트레이트 (휠): A♠ 2♥ 3♦ 4♣ 5♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.TWO),
      c(Suit.DIAMOND, Rank.THREE), c(Suit.CLUB, Rank.FOUR), c(Suit.SPADE, Rank.FIVE),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.STRAIGHT);
  });

  test('트리플: 9♠ 9♥ 9♦ K♣ 4♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.NINE), c(Suit.HEART, Rank.NINE),
      c(Suit.DIAMOND, Rank.NINE), c(Suit.CLUB, Rank.KING), c(Suit.SPADE, Rank.FOUR),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.THREE_OF_A_KIND);
  });

  test('투페어: J♠ J♥ 4♦ 4♣ A♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.JACK), c(Suit.HEART, Rank.JACK),
      c(Suit.DIAMOND, Rank.FOUR), c(Suit.CLUB, Rank.FOUR), c(Suit.SPADE, Rank.ACE),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.TWO_PAIR);
  });

  test('원페어: Q♠ Q♥ A♦ 7♣ 3♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.QUEEN), c(Suit.HEART, Rank.QUEEN),
      c(Suit.DIAMOND, Rank.ACE), c(Suit.CLUB, Rank.SEVEN), c(Suit.SPADE, Rank.THREE),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.ONE_PAIR);
  });

  test('하이카드: A♠ K♥ Q♦ J♣ 9♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.KING),
      c(Suit.DIAMOND, Rank.QUEEN), c(Suit.CLUB, Rank.JACK), c(Suit.SPADE, Rank.NINE),
    ];
    expect(getCategory(evaluate5Cards(cards))).toBe(HandCategory.HIGH_CARD);
  });

  test('키커 비교: AA+K vs AA+Q → AA+K 승리', () => {
    const aaK = evaluate5Cards([
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.ACE),
      c(Suit.DIAMOND, Rank.KING), c(Suit.CLUB, Rank.SEVEN), c(Suit.SPADE, Rank.THREE),
    ]);
    const aaQ = evaluate5Cards([
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.ACE),
      c(Suit.DIAMOND, Rank.QUEEN), c(Suit.CLUB, Rank.SEVEN), c(Suit.SPADE, Rank.THREE),
    ]);
    expect(aaK).toBeGreaterThan(aaQ);
  });

  test('카테고리 우선순위: 플러시 > 스트레이트', () => {
    const flush = evaluate5Cards([
      c(Suit.SPADE, Rank.ACE), c(Suit.SPADE, Rank.JACK),
      c(Suit.SPADE, Rank.EIGHT), c(Suit.SPADE, Rank.FIVE), c(Suit.SPADE, Rank.TWO),
    ]);
    const straight = evaluate5Cards([
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.KING),
      c(Suit.DIAMOND, Rank.QUEEN), c(Suit.CLUB, Rank.JACK), c(Suit.SPADE, Rank.TEN),
    ]);
    expect(flush).toBeGreaterThan(straight);
  });
});

describe('evaluate7Cards', () => {
  test('7장 중 최적 5장 선택: 풀하우스', () => {
    const cards = [
      c(Suit.SPADE, Rank.KING), c(Suit.HEART, Rank.KING), c(Suit.DIAMOND, Rank.KING),
      c(Suit.CLUB, Rank.SEVEN), c(Suit.SPADE, Rank.SEVEN),
      c(Suit.HEART, Rank.TWO), c(Suit.DIAMOND, Rank.THREE),
    ];
    expect(getCategory(evaluate7Cards(cards))).toBe(HandCategory.FULL_HOUSE);
  });

  test('7장 중 스트레이트 플러시 발견', () => {
    const cards = [
      c(Suit.HEART, Rank.FIVE), c(Suit.HEART, Rank.SIX), c(Suit.HEART, Rank.SEVEN),
      c(Suit.HEART, Rank.EIGHT), c(Suit.HEART, Rank.NINE),
      c(Suit.SPADE, Rank.KING), c(Suit.DIAMOND, Rank.TWO),
    ];
    expect(getCategory(evaluate7Cards(cards))).toBe(HandCategory.STRAIGHT_FLUSH);
  });

  test('7장이 아니면 에러', () => {
    const fiveCards = [
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.KING),
      c(Suit.DIAMOND, Rank.QUEEN), c(Suit.CLUB, Rank.JACK), c(Suit.SPADE, Rank.TEN),
    ];
    expect(() => evaluate7Cards(fiveCards)).toThrow();
  });

  test('동일한 5장 핸드면 score 동일 (split pot)', () => {
    const hand1 = [
      c(Suit.SPADE, Rank.TEN), c(Suit.HEART, Rank.JACK),
      c(Suit.DIAMOND, Rank.QUEEN), c(Suit.CLUB, Rank.KING), c(Suit.SPADE, Rank.ACE),
      c(Suit.HEART, Rank.TWO), c(Suit.DIAMOND, Rank.THREE),
    ];
    const hand2 = [
      c(Suit.SPADE, Rank.TEN), c(Suit.HEART, Rank.JACK),
      c(Suit.DIAMOND, Rank.QUEEN), c(Suit.CLUB, Rank.KING), c(Suit.SPADE, Rank.ACE),
      c(Suit.CLUB, Rank.FOUR), c(Suit.DIAMOND, Rank.FIVE),
    ];
    expect(evaluate7Cards(hand1)).toBe(evaluate7Cards(hand2));
  });
});
