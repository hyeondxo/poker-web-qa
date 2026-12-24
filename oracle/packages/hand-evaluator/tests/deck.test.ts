import { describe, test, expect } from 'vitest';
import { Deck } from '../src/deck.js';
import { DECK_SIZE } from '@poker/shared';

describe('Deck', () => {
  test('52장 모두 고유', () => {
    const deck = new Deck();
    deck.shuffle();
    const cards = new Set<number>();
    for (let i = 0; i < DECK_SIZE; i++) {
      cards.add(deck.draw());
    }
    expect(cards.size).toBe(52);
  });

  test('셔플 후 순서 변경됨', () => {
    const deck1 = new Deck();
    const deck2 = new Deck();
    deck1.shuffle();
    deck2.shuffle();
    const cards1: number[] = [];
    const cards2: number[] = [];
    for (let i = 0; i < DECK_SIZE; i++) {
      cards1.push(deck1.draw());
      cards2.push(deck2.draw());
    }
    expect(cards1).not.toEqual(cards2);
  });

  test('52장 초과 드로우 시 에러', () => {
    const deck = new Deck();
    deck.shuffle();
    for (let i = 0; i < DECK_SIZE; i++) {
      deck.draw();
    }
    expect(() => deck.draw()).toThrow('Deck exhausted');
  });

  test('리셋 후 재사용 가능', () => {
    const deck = new Deck();
    deck.shuffle();
    for (let i = 0; i < DECK_SIZE; i++) {
      deck.draw();
    }
    deck.reset();
    expect(() => {
      for (let i = 0; i < DECK_SIZE; i++) {
        deck.draw();
      }
    }).not.toThrow();
  });

  test('드로우한 카드는 0~51 범위', () => {
    const deck = new Deck();
    deck.shuffle();
    for (let i = 0; i < DECK_SIZE; i++) {
      const card = deck.draw();
      expect(card).toBeGreaterThanOrEqual(0);
      expect(card).toBeLessThan(DECK_SIZE);
    }
  });
});
