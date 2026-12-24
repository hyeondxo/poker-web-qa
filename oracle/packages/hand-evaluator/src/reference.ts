import {
  type Card, RANK_COUNT,
  HandCategory, SCORE_BASE,
} from '@poker/shared';

/**
 * 5장 핸드를 평가하여 절대 점수를 반환한다.
 * score = category * SCORE_BASE + sub_rank
 * 내부 전용: 테이블 생성 및 테스트 검증에 사용.
 */
export function evaluate5Cards(cards: Card[]): number {
  if (cards.length !== 5) {
    throw new Error(`정확히 5장이 필요합니다. 받은 장수: ${cards.length}`);
  }

  const ranks: number[] = [];
  const suits: number[] = [];
  for (let i = 0; i < 5; i++) {
    ranks.push(cards[i] % RANK_COUNT);
    suits.push((cards[i] / RANK_COUNT) | 0);
  }

  ranks.sort((a, b) => b - a);

  const isFlush =
    suits[0] === suits[1] &&
    suits[1] === suits[2] &&
    suits[2] === suits[3] &&
    suits[3] === suits[4];

  let isStraight = false;
  let straightHigh = -1;

  if (
    ranks[0] !== ranks[1] &&
    ranks[1] !== ranks[2] &&
    ranks[2] !== ranks[3] &&
    ranks[3] !== ranks[4]
  ) {
    if (ranks[0] - ranks[4] === 4) {
      isStraight = true;
      straightHigh = ranks[0];
    }
    if (ranks[0] === 12 && ranks[1] === 3 && ranks[2] === 2 && ranks[3] === 1 && ranks[4] === 0) {
      isStraight = true;
      straightHigh = 3; // 5-high
    }
  }

  const freq = new Map<number, number>();
  for (const r of ranks) {
    freq.set(r, (freq.get(r) ?? 0) + 1);
  }
  const groups = [...freq.entries()].sort((a, b) => b[1] - a[1] || b[0] - a[0]);

  if (isStraight && isFlush) {
    if (straightHigh === 12) {
      return HandCategory.ROYAL_FLUSH * SCORE_BASE + straightHigh;
    }
    return HandCategory.STRAIGHT_FLUSH * SCORE_BASE + straightHigh;
  }

  if (groups[0][1] === 4) {
    return HandCategory.FOUR_OF_A_KIND * SCORE_BASE + groups[0][0] * 13 + groups[1][0];
  }

  if (groups[0][1] === 3 && groups[1][1] === 2) {
    return HandCategory.FULL_HOUSE * SCORE_BASE + groups[0][0] * 13 + groups[1][0];
  }

  if (isFlush) {
    return (
      HandCategory.FLUSH * SCORE_BASE +
      ranks[0] * 28561 + ranks[1] * 2197 + ranks[2] * 169 + ranks[3] * 13 + ranks[4]
    );
  }

  if (isStraight) {
    return HandCategory.STRAIGHT * SCORE_BASE + straightHigh;
  }

  if (groups[0][1] === 3) {
    const kickers = groups.slice(1).map((g) => g[0]).sort((a, b) => b - a);
    return (
      HandCategory.THREE_OF_A_KIND * SCORE_BASE +
      groups[0][0] * 169 + kickers[0] * 13 + kickers[1]
    );
  }

  if (groups[0][1] === 2 && groups[1][1] === 2) {
    const highPair = Math.max(groups[0][0], groups[1][0]);
    const lowPair = Math.min(groups[0][0], groups[1][0]);
    const kicker = groups[2][0];
    return HandCategory.TWO_PAIR * SCORE_BASE + highPair * 169 + lowPair * 13 + kicker;
  }

  if (groups[0][1] === 2) {
    const kickers = groups.slice(1).map((g) => g[0]).sort((a, b) => b - a);
    return (
      HandCategory.ONE_PAIR * SCORE_BASE +
      groups[0][0] * 2197 + kickers[0] * 169 + kickers[1] * 13 + kickers[2]
    );
  }

  return (
    HandCategory.HIGH_CARD * SCORE_BASE +
    ranks[0] * 28561 + ranks[1] * 2197 + ranks[2] * 169 + ranks[3] * 13 + ranks[4]
  );
}

/**
 * 7장에서 가능한 21개 5장 조합(C(7,5)) 중 최고 점수를 반환한다.
 */
export function evaluate7Cards(cards: Card[]): number {
  if (cards.length !== 7) {
    throw new Error(`정확히 7장이 필요합니다. 받은 장수: ${cards.length}`);
  }

  let best = 0;
  for (let skip1 = 0; skip1 < 7; skip1++) {
    for (let skip2 = skip1 + 1; skip2 < 7; skip2++) {
      const hand5: Card[] = [];
      for (let i = 0; i < 7; i++) {
        if (i !== skip1 && i !== skip2) hand5.push(cards[i]);
      }
      const score = evaluate5Cards(hand5);
      if (score > best) best = score;
    }
  }
  return best;
}
