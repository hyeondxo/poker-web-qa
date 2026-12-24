import { type Card, DECK_SIZE } from '@poker/shared';

export class Deck {
  private cards: Card[];
  private position: number;

  constructor() {
    this.cards = Array.from({ length: DECK_SIZE }, (_, i) => i);
    this.position = 0;
  }

  shuffle(): void {
    for (let i = DECK_SIZE - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      const tmp = this.cards[i];
      this.cards[i] = this.cards[j];
      this.cards[j] = tmp;
    }
    this.position = 0;
  }

  draw(): Card {
    if (this.position >= DECK_SIZE) {
      throw new Error('Deck exhausted');
    }
    return this.cards[this.position++];
  }

  /** 드로우 위치만 초기화한다. 카드 순서는 유지되므로, 새 게임에는 shuffle()을 별도 호출해야 한다. */
  reset(): void {
    this.position = 0;
  }

  get remaining(): number {
    return DECK_SIZE - this.position;
  }
}
