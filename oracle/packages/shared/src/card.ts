export type Card = number; // 0~51

export enum Suit {
  CLUB = 0,
  DIAMOND = 1,
  HEART = 2,
  SPADE = 3,
}

export enum Rank {
  TWO = 0,
  THREE = 1,
  FOUR = 2,
  FIVE = 3,
  SIX = 4,
  SEVEN = 5,
  EIGHT = 6,
  NINE = 7,
  TEN = 8,
  JACK = 9,
  QUEEN = 10,
  KING = 11,
  ACE = 12,
}

export const SUIT_COUNT = 4;
export const RANK_COUNT = 13;
export const DECK_SIZE = SUIT_COUNT * RANK_COUNT; // 52

export function toCard(suit: Suit, rank: Rank): Card {
  return suit * RANK_COUNT + rank;
}

export function toSuit(card: Card): Suit {
  return (card / RANK_COUNT) | 0;
}

export function toRank(card: Card): Rank {
  return card % RANK_COUNT;
}

export function cardToString(card: Card): string {
  const rankNames = '23456789TJQKA';
  const suitNames = '♣♦♥♠';
  return rankNames[toRank(card)] + suitNames[toSuit(card)];
}
