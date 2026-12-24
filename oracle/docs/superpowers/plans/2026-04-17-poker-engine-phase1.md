# 포커 엔진 1단계 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 텍사스 홀덤용 룩업 테이블 기반 핸드 평가기를 pnpm 모노레포에 구현한다.

**Architecture:** 두 개의 패키지(`shared`, `hand-evaluator`)로 구성된 pnpm 워크스페이스. `shared`는 순수 타입만 담당하고, `hand-evaluator`는 Deck과 룩업 테이블 평가기를 포함한다. 평가기는 flush/non-flush 두 경로의 사전 계산 테이블을 사용하여 O(7)에 7장 핸드를 판정한다.

**Tech Stack:** TypeScript 5.x, pnpm workspace, Vitest

---

## 설계 노트: 룩업 테이블 전략

스펙은 Two Plus Two trie(~32MB)를 언급하지만, 구현에서는 **주파수 기반 룩업 테이블(~240KB)**을 사용한다.

**이유:**
- TypeScript/V8 환경에서 32MB Int32Array는 GC 부담과 캐시 미스가 큼
- 주파수 기반은 L2 캐시에 들어가 실제 처리량이 더 높음
- 평가 시간 복잡도는 동일 (O(7))
- 같은 `HandEvaluator` 인터페이스 뒤에 숨겨져 있으므로 Two Plus Two trie로 교체 가능

**원리:**
- **Non-flush 경로**: 7장의 랭크 빈도 벡터를 해시 → Map에서 점수 조회 (~49K 엔트리)
- **Flush 경로**: 플러시 수트 카드의 랭크 비트마스크 → Int32Array에서 점수 조회 (8192 엔트리)
- 5+ 동일 수트 시 풀하우스/포카드가 수학적으로 불가능하므로, 두 경로 분기가 항상 정확함

**점수 인코딩:**
```
score = category * 371293 + sub_rank
```
- 371293 = 13^5 (가능한 최대 sub_rank + 1)
- score 하나만 비교하면 category + 키커까지 포함한 승패가 결정됨
- category는 `Math.floor(score / 371293)`로 역산 (UI 표시용)

---

## 파일 구조

### 생성할 파일

```
online-poker/
├── .gitignore
├── package.json                          ← pnpm workspace 루트
├── pnpm-workspace.yaml
├── tsconfig.base.json
├── vitest.workspace.ts
│
└── packages/
    ├── shared/
    │   ├── package.json
    │   ├── tsconfig.json
    │   └── src/
    │       ├── card.ts                   ← Card, Suit, Rank, 유틸 함수
    │       ├── hand-rank.ts              ← HandCategory enum
    │       ├── types.ts                  ← HandResult, HandEvaluator 인터페이스
    │       └── index.ts                  ← re-export
    │
    └── hand-evaluator/
        ├── package.json
        ├── tsconfig.json
        ├── src/
        │   ├── deck.ts                   ← Deck 클래스
        │   ├── reference.ts              ← 참조 평가기 (테이블 생성 + 테스트용)
        │   ├── lookup-table.ts           ← 테이블 생성기
        │   ├── evaluator.ts              ← LookupTableEvaluator
        │   └── index.ts                  ← public API
        └── tests/
            ├── card.test.ts
            ├── deck.test.ts
            ├── reference.test.ts
            ├── evaluator.test.ts
            └── benchmark.test.ts
```

---

## Task 1: 프로젝트 스캐폴딩

**Files:**
- Create: `.gitignore`
- Create: `package.json`
- Create: `pnpm-workspace.yaml`
- Create: `tsconfig.base.json`
- Create: `vitest.workspace.ts`

- [ ] **Step 1: git 저장소 초기화**

```bash
cd online-poker
git init
```

- [ ] **Step 2: .gitignore 생성**

```gitignore
node_modules/
dist/
*.tsbuildinfo
.DS_Store
coverage/
```

- [ ] **Step 3: 루트 package.json 생성**

```json
{
  "name": "online-poker",
  "private": true,
  "type": "module",
  "scripts": {
    "test": "vitest run",
    "test:watch": "vitest"
  },
  "devDependencies": {
    "typescript": "^5.7.0",
    "vitest": "^3.1.0"
  }
}
```

- [ ] **Step 4: pnpm-workspace.yaml 생성**

```yaml
packages:
  - "packages/*"
```

- [ ] **Step 5: tsconfig.base.json 생성**

```json
{
  "compilerOptions": {
    "target": "ES2022",
    "module": "ESNext",
    "moduleResolution": "bundler",
    "strict": true,
    "declaration": true,
    "declarationMap": true,
    "sourceMap": true,
    "outDir": "dist",
    "rootDir": "src",
    "esModuleInterop": true,
    "skipLibCheck": true,
    "forceConsistentCasingInFileNames": true
  }
}
```

- [ ] **Step 6: vitest.workspace.ts 생성**

```typescript
import { defineWorkspace } from 'vitest/config';

export default defineWorkspace([
  'packages/*/vitest.config.ts',
]);
```

- [ ] **Step 7: 의존성 설치**

```bash
pnpm install
```

Expected: `node_modules/` 생성, lockfile 생성

- [ ] **Step 8: 커밋**

```bash
git add .gitignore package.json pnpm-workspace.yaml tsconfig.base.json vitest.workspace.ts pnpm-lock.yaml
git commit -m "chore: 프로젝트 스캐폴딩 (pnpm workspace + TypeScript + Vitest)"
```

---

## Task 2: shared 패키지 — Card 타입

**Files:**
- Create: `packages/shared/package.json`
- Create: `packages/shared/tsconfig.json`
- Create: `packages/shared/vitest.config.ts`
- Create: `packages/shared/src/card.ts`
- Create: `packages/shared/src/index.ts`
- Test: `packages/hand-evaluator/tests/card.test.ts` (Task 4에서 생성)

- [ ] **Step 1: shared 패키지 설정 파일 생성**

`packages/shared/package.json`:
```json
{
  "name": "@poker/shared",
  "version": "0.0.1",
  "type": "module",
  "main": "./src/index.ts",
  "types": "./src/index.ts",
  "exports": {
    ".": "./src/index.ts"
  }
}
```

`packages/shared/tsconfig.json`:
```json
{
  "extends": "../../tsconfig.base.json",
  "compilerOptions": {
    "outDir": "dist",
    "rootDir": "src"
  },
  "include": ["src"]
}
```

- [ ] **Step 2: card.ts 구현**

`packages/shared/src/card.ts`:
```typescript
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
```

- [ ] **Step 3: index.ts re-export**

`packages/shared/src/index.ts`:
```typescript
export {
  type Card,
  Suit,
  Rank,
  SUIT_COUNT,
  RANK_COUNT,
  DECK_SIZE,
  toCard,
  toSuit,
  toRank,
  cardToString,
} from './card.js';
```

- [ ] **Step 4: 커밋**

```bash
git add packages/shared/
git commit -m "feat: shared 패키지 — Card 타입, Suit/Rank enum, 유틸 함수"
```

---

## Task 3: shared 패키지 — Hand 타입

**Files:**
- Create: `packages/shared/src/hand-rank.ts`
- Create: `packages/shared/src/types.ts`
- Modify: `packages/shared/src/index.ts`

- [ ] **Step 1: hand-rank.ts 구현**

`packages/shared/src/hand-rank.ts`:
```typescript
export enum HandCategory {
  HIGH_CARD = 0,
  ONE_PAIR = 1,
  TWO_PAIR = 2,
  THREE_OF_A_KIND = 3,
  STRAIGHT = 4,
  FLUSH = 5,
  FULL_HOUSE = 6,
  FOUR_OF_A_KIND = 7,
  STRAIGHT_FLUSH = 8,
  ROYAL_FLUSH = 9,
}

/**
 * 점수 인코딩 상수.
 * score = category * SCORE_BASE + sub_rank
 * 이 값은 13^5로, 어떤 카테고리의 최대 sub_rank보다 항상 크다.
 */
export const SCORE_BASE = 371293; // 13 ** 5

export function categoryFromScore(score: number): HandCategory {
  return (score / SCORE_BASE) | 0;
}
```

- [ ] **Step 2: types.ts 구현**

`packages/shared/src/types.ts`:
```typescript
import type { Card } from './card.js';
import type { HandCategory } from './hand-rank.js';

export interface HandResult {
  /** 족보 종류 (UI 표시용) */
  category: HandCategory;
  /** 절대 강도. 이 숫자만 비교하면 승패가 결정된다. 높을수록 강함. */
  score: number;
}

export interface HandEvaluator {
  /** 정확히 7장을 받아 최적의 5장 조합으로 판정한다. */
  evaluate(cards: Card[]): HandResult;
}
```

- [ ] **Step 3: index.ts 업데이트**

`packages/shared/src/index.ts`에 추가:
```typescript
export {
  HandCategory,
  SCORE_BASE,
  categoryFromScore,
} from './hand-rank.js';

export type { HandResult, HandEvaluator } from './types.js';
```

- [ ] **Step 4: 커밋**

```bash
git add packages/shared/
git commit -m "feat: shared 패키지 — HandCategory, HandResult, HandEvaluator 인터페이스"
```

---

## Task 4: hand-evaluator 패키지 — Deck + 테스트

**Files:**
- Create: `packages/hand-evaluator/package.json`
- Create: `packages/hand-evaluator/tsconfig.json`
- Create: `packages/hand-evaluator/vitest.config.ts`
- Create: `packages/hand-evaluator/src/deck.ts`
- Create: `packages/hand-evaluator/tests/card.test.ts`
- Create: `packages/hand-evaluator/tests/deck.test.ts`

- [ ] **Step 1: hand-evaluator 패키지 설정 파일 생성**

`packages/hand-evaluator/package.json`:
```json
{
  "name": "@poker/hand-evaluator",
  "version": "0.0.1",
  "type": "module",
  "main": "./src/index.ts",
  "types": "./src/index.ts",
  "exports": {
    ".": "./src/index.ts"
  },
  "dependencies": {
    "@poker/shared": "workspace:*"
  }
}
```

`packages/hand-evaluator/tsconfig.json`:
```json
{
  "extends": "../../tsconfig.base.json",
  "compilerOptions": {
    "outDir": "dist",
    "rootDir": "src"
  },
  "include": ["src"],
  "references": [{ "path": "../shared" }]
}
```

`packages/hand-evaluator/vitest.config.ts`:
```typescript
import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    include: ['tests/**/*.test.ts'],
  },
});
```

`packages/shared/vitest.config.ts` (Task 2에서 누락 — 여기서 생성):
```typescript
import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    include: ['tests/**/*.test.ts'],
  },
});
```

- [ ] **Step 2: pnpm install로 워크스페이스 링크**

```bash
pnpm install
```

Expected: `@poker/shared`가 `@poker/hand-evaluator`에서 import 가능

- [ ] **Step 3: Card 테스트 작성**

`packages/hand-evaluator/tests/card.test.ts`:
```typescript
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
```

- [ ] **Step 4: Card 테스트 실행 — 통과 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/card.test.ts
```

Expected: 3 tests PASS

- [ ] **Step 5: Deck 테스트 작성 (실패 예상)**

`packages/hand-evaluator/tests/deck.test.ts`:
```typescript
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
    // 두 번 셔플한 결과가 동일할 확률은 1/52! ≈ 0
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
    // 리셋 후 다시 52장 드로우 가능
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
```

- [ ] **Step 6: Deck 테스트 실행 — 실패 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/deck.test.ts
```

Expected: FAIL — `Cannot find module '../src/deck.js'`

- [ ] **Step 7: Deck 구현**

`packages/hand-evaluator/src/deck.ts`:
```typescript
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

  reset(): void {
    this.position = 0;
  }

  get remaining(): number {
    return DECK_SIZE - this.position;
  }
}
```

- [ ] **Step 8: Deck 테스트 실행 — 통과 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/deck.test.ts
```

Expected: 5 tests PASS

- [ ] **Step 9: 커밋**

```bash
git add packages/
git commit -m "feat: hand-evaluator 패키지 — Deck 클래스 + Card/Deck 테스트"
```

---

## Task 5: 5카드 참조 평가기

**Files:**
- Create: `packages/hand-evaluator/src/reference.ts`
- Create: `packages/hand-evaluator/tests/reference.test.ts`

- [ ] **Step 1: 5카드 참조 평가기 테스트 작성 (실패 예상)**

`packages/hand-evaluator/tests/reference.test.ts`:
```typescript
import { describe, test, expect } from 'vitest';
import { evaluate5Cards } from '../src/reference.js';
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
      c(Suit.SPADE, Rank.ACE),
      c(Suit.SPADE, Rank.KING),
      c(Suit.SPADE, Rank.QUEEN),
      c(Suit.SPADE, Rank.JACK),
      c(Suit.SPADE, Rank.TEN),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.ROYAL_FLUSH);
  });

  test('스트레이트 플러시: 9♥ 8♥ 7♥ 6♥ 5♥', () => {
    const cards = [
      c(Suit.HEART, Rank.NINE),
      c(Suit.HEART, Rank.EIGHT),
      c(Suit.HEART, Rank.SEVEN),
      c(Suit.HEART, Rank.SIX),
      c(Suit.HEART, Rank.FIVE),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.STRAIGHT_FLUSH);
  });

  test('에이스 로우 스트레이트 플러시 (스틸 휠): A♦ 2♦ 3♦ 4♦ 5♦', () => {
    const cards = [
      c(Suit.DIAMOND, Rank.ACE),
      c(Suit.DIAMOND, Rank.TWO),
      c(Suit.DIAMOND, Rank.THREE),
      c(Suit.DIAMOND, Rank.FOUR),
      c(Suit.DIAMOND, Rank.FIVE),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.STRAIGHT_FLUSH);
  });

  test('포카드: A♠ A♥ A♦ A♣ K♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.ACE),
      c(Suit.HEART, Rank.ACE),
      c(Suit.DIAMOND, Rank.ACE),
      c(Suit.CLUB, Rank.ACE),
      c(Suit.SPADE, Rank.KING),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.FOUR_OF_A_KIND);
  });

  test('풀하우스: K♠ K♥ K♦ 7♣ 7♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.KING),
      c(Suit.HEART, Rank.KING),
      c(Suit.DIAMOND, Rank.KING),
      c(Suit.CLUB, Rank.SEVEN),
      c(Suit.SPADE, Rank.SEVEN),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.FULL_HOUSE);
  });

  test('플러시: A♠ J♠ 8♠ 5♠ 2♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.ACE),
      c(Suit.SPADE, Rank.JACK),
      c(Suit.SPADE, Rank.EIGHT),
      c(Suit.SPADE, Rank.FIVE),
      c(Suit.SPADE, Rank.TWO),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.FLUSH);
  });

  test('스트레이트: 9♠ 8♥ 7♦ 6♣ 5♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.NINE),
      c(Suit.HEART, Rank.EIGHT),
      c(Suit.DIAMOND, Rank.SEVEN),
      c(Suit.CLUB, Rank.SIX),
      c(Suit.SPADE, Rank.FIVE),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.STRAIGHT);
  });

  test('에이스 로우 스트레이트 (휠): A♠ 2♥ 3♦ 4♣ 5♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.ACE),
      c(Suit.HEART, Rank.TWO),
      c(Suit.DIAMOND, Rank.THREE),
      c(Suit.CLUB, Rank.FOUR),
      c(Suit.SPADE, Rank.FIVE),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.STRAIGHT);
  });

  test('트리플: 9♠ 9♥ 9♦ K♣ 4♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.NINE),
      c(Suit.HEART, Rank.NINE),
      c(Suit.DIAMOND, Rank.NINE),
      c(Suit.CLUB, Rank.KING),
      c(Suit.SPADE, Rank.FOUR),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.THREE_OF_A_KIND);
  });

  test('투페어: J♠ J♥ 4♦ 4♣ A♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.JACK),
      c(Suit.HEART, Rank.JACK),
      c(Suit.DIAMOND, Rank.FOUR),
      c(Suit.CLUB, Rank.FOUR),
      c(Suit.SPADE, Rank.ACE),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.TWO_PAIR);
  });

  test('원페어: Q♠ Q♥ A♦ 7♣ 3♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.QUEEN),
      c(Suit.HEART, Rank.QUEEN),
      c(Suit.DIAMOND, Rank.ACE),
      c(Suit.CLUB, Rank.SEVEN),
      c(Suit.SPADE, Rank.THREE),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.ONE_PAIR);
  });

  test('하이카드: A♠ K♥ Q♦ J♣ 9♠', () => {
    const cards = [
      c(Suit.SPADE, Rank.ACE),
      c(Suit.HEART, Rank.KING),
      c(Suit.DIAMOND, Rank.QUEEN),
      c(Suit.CLUB, Rank.JACK),
      c(Suit.SPADE, Rank.NINE),
    ];
    const score = evaluate5Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.HIGH_CARD);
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
```

- [ ] **Step 2: 테스트 실행 — 실패 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/reference.test.ts
```

Expected: FAIL — `Cannot find module '../src/reference.js'`

- [ ] **Step 3: evaluate5Cards 구현**

`packages/hand-evaluator/src/reference.ts`:
```typescript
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
  // 랭크와 수트 추출
  const ranks: number[] = [];
  const suits: number[] = [];
  for (let i = 0; i < 5; i++) {
    ranks.push(cards[i] % RANK_COUNT);
    suits.push((cards[i] / RANK_COUNT) | 0);
  }

  // 내림차순 정렬
  ranks.sort((a, b) => b - a);

  // 플러시 판정
  const isFlush =
    suits[0] === suits[1] &&
    suits[1] === suits[2] &&
    suits[2] === suits[3] &&
    suits[3] === suits[4];

  // 스트레이트 판정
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
    // 에이스 로우 스트레이트 (A-5-4-3-2)
    if (ranks[0] === 12 && ranks[1] === 3 && ranks[2] === 2 && ranks[3] === 1 && ranks[4] === 0) {
      isStraight = true;
      straightHigh = 3; // 5-high
    }
  }

  // 랭크 빈도수 계산
  const freq = new Map<number, number>();
  for (const r of ranks) {
    freq.set(r, (freq.get(r) ?? 0) + 1);
  }
  const groups = [...freq.entries()].sort((a, b) => b[1] - a[1] || b[0] - a[0]);

  // --- 족보 판정 ---

  // 스트레이트 플러시 / 로열 플러시
  if (isStraight && isFlush) {
    if (straightHigh === 12) {
      return HandCategory.ROYAL_FLUSH * SCORE_BASE + straightHigh;
    }
    return HandCategory.STRAIGHT_FLUSH * SCORE_BASE + straightHigh;
  }

  // 포카드
  if (groups[0][1] === 4) {
    return HandCategory.FOUR_OF_A_KIND * SCORE_BASE + groups[0][0] * 13 + groups[1][0];
  }

  // 풀하우스
  if (groups[0][1] === 3 && groups[1][1] === 2) {
    return HandCategory.FULL_HOUSE * SCORE_BASE + groups[0][0] * 13 + groups[1][0];
  }

  // 플러시
  if (isFlush) {
    return (
      HandCategory.FLUSH * SCORE_BASE +
      ranks[0] * 28561 + ranks[1] * 2197 + ranks[2] * 169 + ranks[3] * 13 + ranks[4]
    );
  }

  // 스트레이트
  if (isStraight) {
    return HandCategory.STRAIGHT * SCORE_BASE + straightHigh;
  }

  // 트리플
  if (groups[0][1] === 3) {
    const kickers = groups.slice(1).map((g) => g[0]).sort((a, b) => b - a);
    return (
      HandCategory.THREE_OF_A_KIND * SCORE_BASE +
      groups[0][0] * 169 + kickers[0] * 13 + kickers[1]
    );
  }

  // 투페어
  if (groups[0][1] === 2 && groups[1][1] === 2) {
    const highPair = Math.max(groups[0][0], groups[1][0]);
    const lowPair = Math.min(groups[0][0], groups[1][0]);
    const kicker = groups[2][0];
    return HandCategory.TWO_PAIR * SCORE_BASE + highPair * 169 + lowPair * 13 + kicker;
  }

  // 원페어
  if (groups[0][1] === 2) {
    const kickers = groups.slice(1).map((g) => g[0]).sort((a, b) => b - a);
    return (
      HandCategory.ONE_PAIR * SCORE_BASE +
      groups[0][0] * 2197 + kickers[0] * 169 + kickers[1] * 13 + kickers[2]
    );
  }

  // 하이카드
  return (
    HandCategory.HIGH_CARD * SCORE_BASE +
    ranks[0] * 28561 + ranks[1] * 2197 + ranks[2] * 169 + ranks[3] * 13 + ranks[4]
  );
}
```

- [ ] **Step 4: 테스트 실행 — 통과 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/reference.test.ts
```

Expected: 14 tests PASS

- [ ] **Step 5: 커밋**

```bash
git add packages/hand-evaluator/
git commit -m "feat: 5카드 참조 평가기 + 14개 정확성 테스트"
```

---

## Task 6: 7카드 참조 평가기

**Files:**
- Modify: `packages/hand-evaluator/src/reference.ts`
- Modify: `packages/hand-evaluator/tests/reference.test.ts`

- [ ] **Step 1: 7카드 테스트 추가 (실패 예상)**

`packages/hand-evaluator/tests/reference.test.ts` 끝에 추가:
```typescript
import { evaluate7Cards } from '../src/reference.js';

describe('evaluate7Cards', () => {
  test('7장 중 최적 5장 선택: 풀하우스 > 플러시', () => {
    // 7장: K♠ K♥ K♦ 7♣ 7♠ 2♥ 3♦
    // 최적 5장: K♠ K♥ K♦ 7♣ 7♠ = 풀하우스
    const cards = [
      c(Suit.SPADE, Rank.KING), c(Suit.HEART, Rank.KING), c(Suit.DIAMOND, Rank.KING),
      c(Suit.CLUB, Rank.SEVEN), c(Suit.SPADE, Rank.SEVEN),
      c(Suit.HEART, Rank.TWO), c(Suit.DIAMOND, Rank.THREE),
    ];
    const score = evaluate7Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.FULL_HOUSE);
  });

  test('7장 중 스트레이트 플러시 발견', () => {
    // 7장: 5♥ 6♥ 7♥ 8♥ 9♥ K♠ 2♦
    const cards = [
      c(Suit.HEART, Rank.FIVE), c(Suit.HEART, Rank.SIX), c(Suit.HEART, Rank.SEVEN),
      c(Suit.HEART, Rank.EIGHT), c(Suit.HEART, Rank.NINE),
      c(Suit.SPADE, Rank.KING), c(Suit.DIAMOND, Rank.TWO),
    ];
    const score = evaluate7Cards(cards);
    expect(getCategory(score)).toBe(HandCategory.STRAIGHT_FLUSH);
  });

  test('7장이 아니면 에러', () => {
    const fiveCards = [
      c(Suit.SPADE, Rank.ACE), c(Suit.HEART, Rank.KING),
      c(Suit.DIAMOND, Rank.QUEEN), c(Suit.CLUB, Rank.JACK), c(Suit.SPADE, Rank.TEN),
    ];
    expect(() => evaluate7Cards(fiveCards)).toThrow();
  });

  test('동일한 5장 핸드면 score 동일 (split pot)', () => {
    // 두 핸드 모두 커뮤니티 카드로 같은 스트레이트
    // 보드: T♠ J♥ Q♦ K♣ A♠ + 홀카드가 영향 없는 조합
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
```

- [ ] **Step 2: 테스트 실행 — 실패 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/reference.test.ts
```

Expected: 새 테스트 FAIL — `evaluate7Cards is not exported`

- [ ] **Step 3: evaluate7Cards 구현**

`packages/hand-evaluator/src/reference.ts` 끝에 추가:
```typescript
/**
 * 7장에서 가능한 21개 5장 조합(C(7,5)) 중 최고 점수를 반환한다.
 * 내부 전용: 테이블 생성 및 테스트 검증에 사용.
 */
export function evaluate7Cards(cards: Card[]): number {
  if (cards.length !== 7) {
    throw new Error(`정확히 7장이 필요합니다. 받은 장수: ${cards.length}`);
  }

  let best = 0;
  // 7장에서 2장을 빼는 모든 조합 = C(7,2) = 21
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
```

- [ ] **Step 4: 테스트 실행 — 통과 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/reference.test.ts
```

Expected: 18 tests PASS (14 기존 + 4 신규)

- [ ] **Step 5: 커밋**

```bash
git add packages/hand-evaluator/
git commit -m "feat: 7카드 참조 평가기 — 21개 조합 브루트포스"
```

---

## Task 7: 룩업 테이블 생성기

**Files:**
- Create: `packages/hand-evaluator/src/lookup-table.ts`
- Create: `packages/hand-evaluator/tests/lookup-table.test.ts`

- [ ] **Step 1: 룩업 테이블 테스트 작성 (실패 예상)**

`packages/hand-evaluator/tests/lookup-table.test.ts`:
```typescript
import { describe, test, expect } from 'vitest';
import { generateFlushTable, generateNonFlushTable, freqToKey } from '../src/lookup-table.js';
import { Suit, Rank, toCard, HandCategory, SCORE_BASE } from '@poker/shared';
import { evaluate7Cards } from '../src/reference.js';

function getCategory(score: number): HandCategory {
  return (score / SCORE_BASE) | 0;
}

describe('generateFlushTable', () => {
  test('테이블이 Int32Array(8192)이다', () => {
    const table = generateFlushTable();
    expect(table).toBeInstanceOf(Int32Array);
    expect(table.length).toBe(8192);
  });

  test('5비트 세트: A-K-Q-J-9 플러시', () => {
    const table = generateFlushTable();
    // A(12) K(11) Q(10) J(9) 9(7) → bitmask
    const mask = (1 << 12) | (1 << 11) | (1 << 10) | (1 << 9) | (1 << 7);
    const score = table[mask];
    expect(getCategory(score)).toBe(HandCategory.FLUSH);
  });

  test('로열 플러시: A-K-Q-J-T', () => {
    const table = generateFlushTable();
    const mask = (1 << 12) | (1 << 11) | (1 << 10) | (1 << 9) | (1 << 8);
    const score = table[mask];
    expect(getCategory(score)).toBe(HandCategory.ROYAL_FLUSH);
  });

  test('스틸 휠 (A-2-3-4-5 스트레이트 플러시)', () => {
    const table = generateFlushTable();
    const mask = (1 << 12) | (1 << 0) | (1 << 1) | (1 << 2) | (1 << 3);
    const score = table[mask];
    expect(getCategory(score)).toBe(HandCategory.STRAIGHT_FLUSH);
  });

  test('6장 플러시에서 스트레이트 플러시 포함 시 SF 반환', () => {
    const table = generateFlushTable();
    // 5-6-7-8-9-K → 9-high SF가 최선
    const mask = (1 << 3) | (1 << 4) | (1 << 5) | (1 << 6) | (1 << 7) | (1 << 11);
    const score = table[mask];
    expect(getCategory(score)).toBe(HandCategory.STRAIGHT_FLUSH);
  });
});

describe('generateNonFlushTable', () => {
  test('테이블에 약 49,000+ 엔트리가 있다', () => {
    const table = generateNonFlushTable();
    expect(table.size).toBeGreaterThan(49000);
    expect(table.size).toBeLessThan(50000);
  });

  test('AAAA+K+Q+J = 포카드', () => {
    const table = generateNonFlushTable();
    // freq: A=4, K=1, Q=1, J=1
    const freq = new Array(13).fill(0);
    freq[Rank.ACE] = 4;
    freq[Rank.KING] = 1;
    freq[Rank.QUEEN] = 1;
    freq[Rank.JACK] = 1;
    const key = freqToKey(freq);
    const score = table.get(key)!;
    expect(getCategory(score)).toBe(HandCategory.FOUR_OF_A_KIND);
  });

  test('KKK+77+23 = 풀하우스', () => {
    const table = generateNonFlushTable();
    const freq = new Array(13).fill(0);
    freq[Rank.KING] = 3;
    freq[Rank.SEVEN] = 2;
    freq[Rank.TWO] = 1;
    freq[Rank.THREE] = 1;
    const key = freqToKey(freq);
    const score = table.get(key)!;
    expect(getCategory(score)).toBe(HandCategory.FULL_HOUSE);
  });
});
```

- [ ] **Step 2: 테스트 실행 — 실패 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/lookup-table.test.ts
```

Expected: FAIL — module not found

- [ ] **Step 3: lookup-table.ts 구현**

`packages/hand-evaluator/src/lookup-table.ts`:
```typescript
import {
  type Card, Suit, RANK_COUNT, SUIT_COUNT,
  HandCategory, SCORE_BASE,
} from '@poker/shared';
import { evaluate5Cards } from './reference.js';

// --- 유틸리티 ---

function popcount(n: number): number {
  n = n - ((n >> 1) & 0x55555555);
  n = (n & 0x33333333) + ((n >> 2) & 0x33333333);
  return (((n + (n >> 4)) & 0x0f0f0f0f) * 0x01010101) >> 24;
}

export function freqToKey(freq: number[]): number {
  let key = 0;
  for (let i = 12; i >= 0; i--) {
    key = key * 5 + freq[i];
  }
  return key;
}

// --- Flush 테이블 ---

// 스트레이트 패턴 (13비트 비트마스크, 높은 순)
const STRAIGHT_MASKS: [number, number][] = [
  [0b1_1111_0000_0000, 12], // A-K-Q-J-T (A-high)
  [0b0_1111_1000_0000, 11], // K-Q-J-T-9
  [0b0_0111_1100_0000, 10], // Q-J-T-9-8
  [0b0_0011_1110_0000, 9],  // J-T-9-8-7
  [0b0_0001_1111_0000, 8],  // T-9-8-7-6
  [0b0_0000_1111_1000, 7],  // 9-8-7-6-5
  [0b0_0000_0111_1100, 6],  // 8-7-6-5-4
  [0b0_0000_0011_1110, 5],  // 7-6-5-4-3
  [0b0_0000_0001_1111, 4],  // 6-5-4-3-2
  [0b1_0000_0000_1111, 3],  // 5-4-3-2-A (wheel)
];

function evaluateFlushMask(mask: number): number {
  // 스트레이트 플러시 확인 (높은 것부터)
  for (const [pattern, high] of STRAIGHT_MASKS) {
    if ((mask & pattern) === pattern) {
      if (high === 12) {
        return HandCategory.ROYAL_FLUSH * SCORE_BASE + high;
      }
      return HandCategory.STRAIGHT_FLUSH * SCORE_BASE + high;
    }
  }

  // 일반 플러시: 상위 5장 선택
  const top5: number[] = [];
  for (let r = 12; r >= 0 && top5.length < 5; r--) {
    if (mask & (1 << r)) top5.push(r);
  }

  return (
    HandCategory.FLUSH * SCORE_BASE +
    top5[0] * 28561 + top5[1] * 2197 + top5[2] * 169 + top5[3] * 13 + top5[4]
  );
}

export function generateFlushTable(): Int32Array {
  const table = new Int32Array(8192); // 2^13

  for (let mask = 0; mask < 8192; mask++) {
    if (popcount(mask) >= 5) {
      table[mask] = evaluateFlushMask(mask);
    }
  }

  return table;
}

// --- Non-flush 테이블 ---

/**
 * 랭크 빈도 벡터를 실제 Card[] 배열로 변환한다.
 * 수트를 순환 배정하여 5+ 동일 수트가 절대 발생하지 않도록 한다.
 */
function freqToCards(freq: number[]): Card[] {
  const cards: Card[] = [];
  let suitIdx = 0;
  for (let rank = 0; rank < RANK_COUNT; rank++) {
    for (let i = 0; i < freq[rank]; i++) {
      const suit = suitIdx % SUIT_COUNT;
      cards.push(suit * RANK_COUNT + rank);
      suitIdx++;
    }
  }
  return cards;
}

/**
 * 7장의 대표 핸드에서 최고의 5장 점수를 계산한다.
 * evaluate7Cards와 동일한 로직이지만 의존성을 분리하기 위해 인라인.
 */
function evaluateBest5of7(cards: Card[]): number {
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

export function generateNonFlushTable(): Map<number, number> {
  const table = new Map<number, number>();
  const freq = new Array(RANK_COUNT).fill(0);

  function enumerate(rank: number, remaining: number): void {
    if (rank === RANK_COUNT) {
      if (remaining === 0) {
        const cards = freqToCards(freq);
        const score = evaluateBest5of7(cards);
        const key = freqToKey(freq);
        table.set(key, score);
      }
      return;
    }
    const maxCount = Math.min(remaining, 4);
    for (let count = 0; count <= maxCount; count++) {
      freq[rank] = count;
      enumerate(rank + 1, remaining - count);
    }
    freq[rank] = 0;
  }

  enumerate(0, 7);
  return table;
}
```

- [ ] **Step 4: 테스트 실행 — 통과 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/lookup-table.test.ts
```

Expected: 8 tests PASS (생성에 수 초 소요될 수 있음)

- [ ] **Step 5: 커밋**

```bash
git add packages/hand-evaluator/
git commit -m "feat: flush/non-flush 룩업 테이블 생성기"
```

---

## Task 8: LookupTableEvaluator + 교차 검증

**Files:**
- Create: `packages/hand-evaluator/src/evaluator.ts`
- Create: `packages/hand-evaluator/tests/evaluator.test.ts`

- [ ] **Step 1: 평가기 테스트 작성 (실패 예상)**

`packages/hand-evaluator/tests/evaluator.test.ts`:
```typescript
import { describe, test, expect, beforeAll } from 'vitest';
import { LookupTableEvaluator } from '../src/evaluator.js';
import { evaluate7Cards } from '../src/reference.js';
import { Deck } from '../src/deck.js';
import {
  Suit, Rank, toCard,
  HandCategory, SCORE_BASE,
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
```

- [ ] **Step 2: 테스트 실행 — 실패 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/evaluator.test.ts
```

Expected: FAIL — module not found

- [ ] **Step 3: LookupTableEvaluator 구현**

`packages/hand-evaluator/src/evaluator.ts`:
```typescript
import {
  type Card, RANK_COUNT, SUIT_COUNT,
  type HandResult, type HandEvaluator,
  HandCategory, SCORE_BASE, categoryFromScore,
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

    // 수트별 카운트 + 랭크 빈도 계산 (O(7))
    const suitCounts = [0, 0, 0, 0];
    const rankFreq = new Array(RANK_COUNT).fill(0);

    for (let i = 0; i < 7; i++) {
      const card = cards[i];
      suitCounts[(card / RANK_COUNT) | 0]++;
      rankFreq[card % RANK_COUNT]++;
    }

    // 플러시 감지
    let flushSuit = -1;
    for (let s = 0; s < SUIT_COUNT; s++) {
      if (suitCounts[s] >= 5) {
        flushSuit = s;
        break;
      }
    }

    if (flushSuit >= 0) {
      // 플러시 경로: 해당 수트 카드의 랭크 비트마스크 생성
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

    // Non-flush 경로: 랭크 빈도 해시 → 테이블 조회
    const key = freqToKey(rankFreq);
    const score = this.nonFlushTable.get(key)!;
    return {
      category: categoryFromScore(score),
      score,
    };
  }
}
```

- [ ] **Step 4: 테스트 실행 — 통과 확인**

```bash
pnpm vitest run packages/hand-evaluator/tests/evaluator.test.ts
```

Expected: 10 tests PASS (교차 검증 포함, 수 초 소요 가능)

- [ ] **Step 5: 커밋**

```bash
git add packages/hand-evaluator/
git commit -m "feat: LookupTableEvaluator — flush/non-flush 룩업 테이블 기반 평가기 + 교차 검증"
```

---

## Task 9: 벤치마크 테스트

**Files:**
- Create: `packages/hand-evaluator/tests/benchmark.test.ts`

- [ ] **Step 1: 벤치마크 테스트 작성**

`packages/hand-evaluator/tests/benchmark.test.ts`:
```typescript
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
    // 미리 핸드를 생성하여 셔플 시간을 측정에서 제외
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

    // 서버 시작 시 1회만 실행되므로 30초까지 허용
    expect(elapsed).toBeLessThan(30000);
    // 생성 후 정상 작동 확인
    const result = evaluator2.evaluate([0, 1, 2, 3, 4, 5, 6]);
    expect(result.score).toBeGreaterThan(0);
  });
});
```

- [ ] **Step 2: 벤치마크 실행**

```bash
pnpm vitest run packages/hand-evaluator/tests/benchmark.test.ts
```

Expected: 2 tests PASS, 콘솔에 처리량 출력 (초당 30만 건 이상 목표)

- [ ] **Step 3: 커밋**

```bash
git add packages/hand-evaluator/tests/benchmark.test.ts
git commit -m "test: 핸드 평가 벤치마크 — 100만 건 평가 + 테이블 생성 시간"
```

---

## Task 10: Public API + 전체 테스트

**Files:**
- Create: `packages/hand-evaluator/src/index.ts`

- [ ] **Step 1: index.ts 작성**

`packages/hand-evaluator/src/index.ts`:
```typescript
export { LookupTableEvaluator } from './evaluator.js';
export { Deck } from './deck.js';
```

- [ ] **Step 2: 전체 테스트 실행**

```bash
pnpm vitest run
```

Expected: 모든 테스트 PASS

- [ ] **Step 3: 커밋**

```bash
git add packages/hand-evaluator/src/index.ts
git commit -m "feat: hand-evaluator public API — LookupTableEvaluator, Deck 내보내기"
```

---

## 완료 기준 체크리스트

- [ ] `pnpm vitest run` — 모든 테스트 통과
- [ ] Card: 52장 고유, 왕복 변환 정확
- [ ] Deck: 셔플, 드로우, 리셋, 범위 검증
- [ ] 참조 평가기: 10개 족보 + 에이스 로우 스트레이트 + 키커 비교
- [ ] LookupTableEvaluator: 7개 족보 판정 + 교차 검증 10,000핸드 + 핸드 비교
- [ ] 벤치마크: 100만 핸드 3초 이내, 테이블 생성 30초 이내
