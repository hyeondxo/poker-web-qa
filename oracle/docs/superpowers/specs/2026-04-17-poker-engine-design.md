# 온라인 포커 게임 엔진 설계 — 1단계: 핵심 게임 로직

## 개요

GGPoker 수준의 온라인 포커 게임을 만들기 위한 프로젝트의 1단계 설계 문서.
1단계는 서버 쪽 순수 게임 로직(Card, Deck, HandEvaluator)에 집중한다.

## 전체 아키텍처 (4단계 로드맵)

| 단계 | 범위 | 기술 |
|---|---|---|
| **1단계 (현재)** | 카드 덱 + 룩업 테이블 핸드 평가기 | TypeScript, pnpm workspace, Vitest |
| 2단계 | 게임 플로우 + 베팅 엔진 | TypeScript |
| 3단계 | WebSocket 서버 + Unity 클라이언트 연동 | Node.js + Socket.io, Unity + C#, Protobuf |
| 4단계 | 로비, 인증, DB, 토너먼트 | PostgreSQL, Redis, AWS |

## 확정된 기술 결정

| 항목 | 결정 | 근거 |
|---|---|---|
| 포커 변형 | 텍사스 홀덤 우선, 오마하/숏덱 확장 가능 구조 | YAGNI — 홀덤에 집중하되 인터페이스로 확장성 확보 |
| 핸드 평가기 | 룩업 테이블 방식 (Two Plus Two) | GGPoker급 성능 목표, 초당 수십만~수백만 건 평가 |
| 클라이언트 | Unity + C# | 네이티브 앱 경험, 크로스플랫폼, 업계 표준 |
| 서버 | Node.js + Socket.io + TypeScript | 실시간 통신에 적합, TypeScript로 타입 안전성 |
| 통신 프로토콜 | Protocol Buffers | C# ↔ TypeScript 타입 자동 생성, 바이너리 효율성, 888poker 사용 사례 |
| 패키지 매니저 | pnpm workspace (Turborepo는 3단계~) | 디스크 효율, 엄격한 의존성, 모노레포 최적 |
| 테스트 | Vitest | TypeScript 네이티브, ESM 친화적, 빠른 실행 |
| 테이블 크기 | 최대 9-max | 2~9인 지원 |
| 규모 | 토너먼트 수백~수천 명 동시 참여 | 멀티 테이블 토너먼트(MTT) 지원 |

## 1단계 프로젝트 구조

```
online-poker/
├── package.json              ← pnpm workspace 루트
├── pnpm-workspace.yaml
├── tsconfig.base.json        ← 공유 TS 설정
├── vitest.workspace.ts       ← Vitest 워크스페이스
│
└── packages/
    ├── shared/               ← 카드, 족보 등 핵심 타입
    │   ├── src/
    │   │   ├── card.ts       ← Suit, Rank, Card
    │   │   ├── hand-rank.ts  ← HandCategory enum
    │   │   └── types.ts      ← HandResult, HandEvaluator 인터페이스
    │   └── package.json
    │
    └── hand-evaluator/       ← 룩업 테이블 생성 + 평가
        ├── src/
        │   ├── deck.ts           ← Deck (셔플, 드로우, 리셋)
        │   ├── lookup-table.ts   ← 테이블 생성기
        │   ├── evaluator.ts      ← 평가기 (테이블 조회)
        │   └── index.ts          ← public API
        ├── tests/
        │   ├── deck.test.ts
        │   ├── evaluator.test.ts ← 알려진 핸드로 정확성 검증
        │   └── benchmark.test.ts ← 성능 벤치마크
        └── package.json
```

`shared`와 `hand-evaluator`를 분리하는 이유: 나중에 `server`, `proto` 등 패키지가 추가될 때 `shared`를 공통으로 참조하기 위함. `Deck`은 게임 로직의 일부이므로 `hand-evaluator`에 배치한다.

## 핵심 타입 설계

### Card (0~51 정수)

카드를 숫자 하나로 표현한다. 객체가 아닌 원시값이라 룩업 테이블 인덱싱에 최적이고 메모리 효율적이다.

```typescript
type Card = number; // 0~51

enum Suit {
  CLUB = 0,     // 0~12
  DIAMOND = 1,  // 13~25
  HEART = 2,    // 26~38
  SPADE = 3,    // 39~51
}

enum Rank {
  TWO = 0, THREE = 1, FOUR = 2, FIVE = 3,
  SIX = 4, SEVEN = 5, EIGHT = 6, NINE = 7,
  TEN = 8, JACK = 9, QUEEN = 10, KING = 11, ACE = 12,
}

const toCard = (suit: Suit, rank: Rank): Card => suit * 13 + rank;
const toSuit = (card: Card): Suit => Math.floor(card / 13);
const toRank = (card: Card): Rank => card % 13;
```

### HandCategory & HandResult

```typescript
enum HandCategory {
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

interface HandResult {
  category: HandCategory;  // 족보 종류
  score: number;           // 동일 족보 내 세부 순위 (높을수록 강함)
}
```

`score`는 단일 숫자로 핸드의 **절대 강도**를 표현한다. `category`와 키커 정보가 모두 score에 인코딩되어 있으므로, 두 핸드를 비교할 때 **`score` 하나만 비교하면 승패가 결정된다** (category를 별도로 비교할 필요 없음). `category` 필드는 UI 표시용(예: "플러시")으로만 사용한다. score가 높을수록 강한 핸드이며, score가 동일하면 무승부(split pot)이다.

### HandEvaluator 인터페이스

```typescript
interface HandEvaluator {
  evaluate(cards: Card[]): HandResult; // 정확히 7장 (홀카드 2장 + 커뮤니티 5장)
}
```

모든 평가기 구현체(룩업 테이블, 알고리즘, WASM)가 이 인터페이스를 따른다. 나중에 교체할 때 나머지 코드를 건드릴 필요 없다. 입력은 **정확히 7장**이며, 7장 중 최적의 5장 조합을 내부적으로 선택한다. 7장이 아닌 입력은 에러를 던진다.

## 룩업 테이블 평가기

### 작동 원리

Two Plus Two 알고리즘은 7장 카드를 하나씩 순서대로 테이블에 "걸어 들어가는" 방식이다.

```
테이블[53 + card1] → 중간값1
테이블[중간값1 + card2] → 중간값2
...
테이블[중간값6 + card7] → 최종 핸드 점수
```

7번의 배열 조회만으로 족보 판정이 끝난다. 반복문도, 정렬도, 조합 탐색도 없다.

### 구현

```typescript
class LookupTableEvaluator implements HandEvaluator {
  private table: Int32Array; // ~32MB, 서버 시작 시 1회 생성

  constructor(table: Int32Array) {
    this.table = table;
  }

  evaluate(cards: Card[]): HandResult {
    let result = this.table[53 + cards[0]];
    for (let i = 1; i < 7; i++) {
      result = this.table[result + cards[i]];
    }
    return {
      category: result >> 12,
      score: result & 0xFFF,
    };
  }
}
```

**Int32Array를 사용하는 이유:** 일반 Array 대비 GC 압박 없음, 메모리 연속 배치로 캐시 친화적. 32MB 테이블을 안정적으로 관리할 수 있다.

**테이블은 생성자 주입:** 테스트 시 작은 mock 테이블 주입 가능, 나중에 파일에서 로드하는 것도 가능.

### 테이블 생성기

```typescript
function generateLookupTable(): Int32Array {
  // 가능한 모든 7장 조합의 결과를 트리 형태로 사전 계산
  // 노드 수: ~32,487,834개
  // 생성 시간: 서버 시작 시 수 초
  // 한 번 생성 후 읽기 전용 (thread-safe)
}
```

테이블은 서버 시작 시 1회 생성되며, 이후 모든 테이블/토너먼트에서 같은 인스턴스를 공유한다. 읽기 전용이므로 동시성 문제가 없다.

## Deck

```typescript
class Deck {
  private cards: Card[];
  private position: number;

  constructor() {
    this.cards = Array.from({ length: 52 }, (_, i) => i);
    this.position = 0;
  }

  shuffle(): void {
    // Fisher-Yates 셔플 — 편향 없는 균일 분포 보장
    for (let i = 51; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [this.cards[i], this.cards[j]] = [this.cards[j], this.cards[i]];
    }
    this.position = 0;
  }

  draw(): Card {
    if (this.position >= 52) throw new Error('Deck exhausted');
    return this.cards[this.position++];
  }

  reset(): void {
    this.position = 0;
  }
}
```

**Fisher-Yates 셔플:** 편향 없는 셔플의 업계 표준. 단, `Math.random()`은 암호학적으로 안전하지 않아서 프로덕션에서는 `crypto.getRandomValues()`로 교체 필요하다.

## 테스트 전략

### 족보 정확성 검증

10개 족보 각각에 대해 알려진 정답 핸드로 테스트한다.

- 로열 플러시, 스트레이트 플러시, 포카드, 풀하우스, 플러시, 스트레이트, 트리플, 투페어, 원페어, 하이카드
- 엣지 케이스: 에이스 로우 스트레이트(A-2-3-4-5), 7장 중 최적 5장 선택, 플러시+스트레이트 동시 가능 시 스트레이트 플러시 판정

### 핸드 비교

- 서로 다른 족보 간 순위 비교 (플러시 > 스트레이트)
- 같은 족보 간 키커 비교 (같은 원페어끼리)
- 완전 동일 핸드 = 무승부 (split pot)
- 9명 핸드 중 최고 핸드 선정

### Deck 테스트

- 52장 모두 고유
- 셔플 후 순서 변경됨
- 52장 초과 드로우 시 에러
- 리셋 후 재사용 가능

### 성능 벤치마크

- 랜덤 핸드 100만 건 평가 목표: 3초 이내 (초당 30만 건 이상)
- 이 기준 미달 시 WASM 교체 트리거

## 확장 경로

1단계 이후의 확장 방향:

- **2단계:** 게임 플로우(프리플랍→플랍→턴→리버), 베팅 엔진, 팟/사이드팟 계산
- **3단계:** Socket.io 서버, Protocol Buffers 정의, Unity 클라이언트 연동
- **4단계:** 로비, 인증, PostgreSQL, Redis, AWS, 토너먼트(MTT)
- **성능:** 병목 확인 시 핸드 평가기를 Rust → WASM으로 교체 (인터페이스 동일)
- **게임 변형:** HandEvaluator 인터페이스를 통해 오마하/숏덱 평가기 추가
