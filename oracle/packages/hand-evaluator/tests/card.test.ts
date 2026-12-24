import { describe, test, expect } from 'vitest';
import {
  Suit, Rank, DECK_SIZE,
  toCard, toSuit, toRank, cardToString,
} from '@poker/shared';

describe('Card', () => {
  test('toCard/toSuit/toRank 왕복 변환', () => {
    for (let s = 0; s < 4; s++) {
      for (let r = 0; r < 13; r++) {
        const card = toCard(s as Suit, r as Rank);
        expect(toSuit(card)).toBe(s);
        expect(toRank(card)).toBe(r);
      }
    }
  });

  test('52장 카드 범위: 0~51', () => {
    const cards = new Set<number>();
    for (let s = 0; s < 4; s++) {
      for (let r = 0; r < 13; r++) {
        const card = toCard(s as Suit, r as Rank);
        expect(card).toBeGreaterThanOrEqual(0);
        expect(card).toBeLessThan(DECK_SIZE);
        cards.add(card);
      }
    }
    expect(cards.size).toBe(52);
  });

  test('cardToString', () => {
    expect(cardToString(toCard(Suit.SPADE, Rank.ACE))).toBe('A♠');
    expect(cardToString(toCard(Suit.HEART, Rank.KING))).toBe('K♥');
    expect(cardToString(toCard(Suit.CLUB, Rank.TWO))).toBe('2♣');
    expect(cardToString(toCard(Suit.DIAMOND, Rank.TEN))).toBe('T♦');
  });
});
