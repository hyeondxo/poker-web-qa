import {
  type Card, RANK_COUNT, SUIT_COUNT,
  type HandResult, type HandEvaluator,
  categoryFromScore,
} from '@poker/shared';
import { generateFlushTable, generateNonFlushTable, freqToKey } from './lookup-table.js';

export class LookupTableEvaluator implements HandEvaluator {
  private flushTable: Int32Array;
  private nonFlushTable: Map<number, number>;

  private constructor(flushTable: Int32Array, nonFlushTable: Map<number, number>) {
    this.flushTable = flushTable;
    this.nonFlushTable = nonFlushTable;
  }

  static create(): LookupTableEvaluator {
    const flushTable = generateFlushTable();
    const nonFlushTable = generateNonFlushTable();
    return new LookupTableEvaluator(flushTable, nonFlushTable);
  }

  evaluate(cards: Card[]): HandResult {
    if (cards.length !== 7) {
      throw new Error(`정확히 7장이 필요합니다. 받은 장수: ${cards.length}`);
    }

    const suitCounts = [0, 0, 0, 0];
    const rankFreq = new Array(RANK_COUNT).fill(0);

    for (let i = 0; i < 7; i++) {
      const card = cards[i];
      suitCounts[(card / RANK_COUNT) | 0]++;
      rankFreq[card % RANK_COUNT]++;
    }

    let flushSuit = -1;
    for (let s = 0; s < SUIT_COUNT; s++) {
      if (suitCounts[s] >= 5) {
        flushSuit = s;
        break;
      }
    }

    if (flushSuit >= 0) {
      let mask = 0;
      for (let i = 0; i < 7; i++) {
        if (((cards[i] / RANK_COUNT) | 0) === flushSuit) {
          mask |= 1 << (cards[i] % RANK_COUNT);
        }
      }
      const score = this.flushTable[mask];
      return {
        category: categoryFromScore(score),
        score,
      };
    }

    const key = freqToKey(rankFreq);
    const score = this.nonFlushTable.get(key);
    if (score === undefined) {
      throw new Error(`유효하지 않은 핸드입니다. 중복 카드가 있는지 확인하세요.`);
    }
    return {
      category: categoryFromScore(score),
      score,
    };
  }
}
