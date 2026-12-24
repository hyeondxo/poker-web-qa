import type { Card } from './card.js';
import type { HandCategory } from './hand-rank.js';

export interface HandResult {
  category: HandCategory;
  score: number;
}

export interface HandEvaluator {
  evaluate(cards: Card[]): HandResult;
}
