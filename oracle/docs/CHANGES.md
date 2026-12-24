# 온라인 포커 게임 엔진 — 1단계 변경 이력

> **최종 수정:** 2026-04-18  
> **상태:** 완료 (47개 테스트 통과, 벤치마크 검증 완료)

---

## 개요

GGPoker 수준의 온라인 포커 게임을 위한 1단계 프로젝트를 완성했습니다. 서버 쪽 순수 게임 로직(Card, Deck, HandEvaluator)에 집중하여 초당 180만 핸드를 평가할 수 있는 고성능 룩업 테이블 기반 평가기를 구현했습니다.

---

## 1단계 구현 완료 사항

### 패키지 구조

**`@poker/shared`** — 핵심 타입 및 인터페이스
- Card 타입 (0~51 정수, 메모리 효율적)
- Suit enum (CLUB, DIAMOND, HEART, SPADE)
- Rank enum (TWO~ACE)
- HandCategory enum (HIGH_CARD~ROYAL_FLUSH, 0~9)
- HandResult 인터페이스 (category + score)
- HandEvaluator 인터페이스 (7장 핸드 평가)

**`@poker/hand-evaluator`** — 룩업 테이블 생성기 및 평가기
- Deck 클래스 (Fisher-Yates 셔플, 드로우, 리셋)
- 참조 평가기 (evaluate5Cards, evaluate7Cards)
- 룩업 테이블 생성기 (flush 테이블 + non-flush 테이블)
- LookupTableEvaluator 클래스 (두 경로의 O(7) 평가)

### 핵심 설계 결정

#### 1. 점수 인코딩

```
score = category * 371293 + sub_rank
```

단일 숫자로 족보 종류와 세부 강도를 모두 인코딩하여, **score 하나만 비교하면 승패가 결정됩니다**. 371293 = 13^5 (최대 sub_rank + 1).

#### 2. 룩업 테이블 전략

Two Plus Two trie (~32MB) 대신 **주파수 기반 룩업 테이블 (~240KB)**을 채택:

- **Flush 테이블:** Int32Array(8192) — 플러시 수트 카드의 랭크 비트마스크
- **Non-flush 테이블:** Map (~49,205 엔트리) — 7장의 랭크 빈도 벡터 해시

**선택 이유:** V8 환경에서 32MB 배열은 GC 부담이 크지만, 240KB는 L2 캐시에 들어가 실제 처리량이 더 높음.

#### 3. 평가 경로 분기

플러시 발생 시 풀하우스/포카드가 수학적으로 불가능하므로, flush/non-flush 분기가 항상 정확함.

---

## 구현된 파일

```
online-poker/
├── package.json                           ← pnpm workspace 루트
├── pnpm-workspace.yaml
├── tsconfig.base.json
│
└── packages/
    ├── shared/
    │   ├── src/
    │   │   ├── card.ts                   (Card, Suit, Rank, 유틸 함수)
    │   │   ├── hand-rank.ts              (HandCategory, SCORE_BASE)
    │   │   ├── types.ts                  (HandResult, HandEvaluator 인터페이스)
    │   │   └── index.ts                  (re-export)
    │   ├── package.json
    │   ├── tsconfig.json
    │   └── vitest.config.ts
    │
    └── hand-evaluator/
        ├── src/
        │   ├── deck.ts                   (Deck 클래스)
        │   ├── reference.ts              (evaluate5Cards, evaluate7Cards)
        │   ├── lookup-table.ts           (테이블 생성기)
        │   ├── evaluator.ts              (LookupTableEvaluator)
        │   └── index.ts                  (public API)
        ├── tests/
        │   ├── card.test.ts              (3개 테스트)
        │   ├── deck.test.ts              (5개 테스트)
        │   ├── reference.test.ts         (18개 테스트)
        │   ├── evaluator.test.ts         (11개 테스트)
        │   ├── lookup-table.test.ts      (8개 테스트)
        │   └── benchmark.test.ts         (2개 테스트)
        ├── package.json
        ├── tsconfig.json
        └── vitest.config.ts
```

---

## 커밋 히스토리

| 커밋 | 메시지 | 설명 |
|------|--------|------|
| 7e02207 | `chore: 프로젝트 스캐폴딩` | pnpm workspace + TypeScript + Vitest 설정 |
| d3325d2 | `feat: shared 패키지` | Card, Rank, Suit, HandCategory, HandEvaluator 인터페이스 |
| 389be55 | `feat: hand-evaluator 패키지` | Deck 클래스 + Card/Deck 테스트 |
| 8e54b0d | `feat: 5카드/7카드 참조 평가기` | 참조 구현 + 18개 정확성 테스트 |
| d489a11 | `feat: 룩업 테이블 생성기` | Flush/Non-flush 테이블 생성기 + 교차 검증 |
| 10d3797 | `test: 핸드 평가 벤치마크` | 100만 건 평가 + 테이블 생성 시간 측정 |
| ffdc655 | `feat: hand-evaluator public API` | LookupTableEvaluator, Deck 내보내기 |
| d730abd | `fix: 코드 리뷰 반영` | 방어적 검증, 주석 보강, vitest 마이그레이션 |
| 30fc052 | `docs: 포커 엔진 1단계 설계 문서` | 설계 문서 + 구현 계획 작성 |

---

## 테스트 결과 (47개 전부 통과)

### Card 테스트 (3개)
- 왕복 변환 정확성 (toCard ↔ toSuit ↔ toRank)
- 52장 카드 범위 (0~51)
- 문자열 표현 (예: A♠, K♥)

### Deck 테스트 (5개)
- 52장 모두 고유
- 셔플 후 순서 변경됨
- 52장 초과 드로우 시 에러
- 리셋 후 재사용 가능
- 드로우 카드 범위 검증

### 참조 평가기 테스트 (18개)
- 로열 플러시, 스트레이트 플러시 (일반 + 휠)
- 포카드, 풀하우스
- 플러시, 스트레이트 (일반 + 에이스 로우)
- 트리플, 투페어, 원페어
- 하이카드
- 키커 비교 (AA+K > AA+Q)
- 카테고리 우선순위 (플러시 > 스트레이트)
- 7장 최적 5장 선택 (3개)

### 룩업 테이블 테스트 (8개)
- Flush 테이블 크기: Int32Array(8192)
- Non-flush 테이블 크기: ~49,000~50,000 엔트리
- 로열 플러시, 스틸 휠 판정
- 6장 플러시에서 스트레이트 플러시 발견
- 포카드, 풀하우스 판정

### LookupTableEvaluator 테스트 (11개)
- 로열 플러시, 스트레이트 플러시
- 포카드, 풀하우스, 플러시, 스트레이트
- 하이카드
- 10,000핸드 교차 검증 (참조 평가기와 일치 100%)
- 핸드 비교 (플러시 > 스트레이트, 키커 비교)
- 7장 입력 검증 (7장 아니면 에러)

### 벤치마크 (2개)
- **100만 핸드 평가:** 550ms (초당 ~1,800,000 핸드) — 목표 30만 건 대비 6배 초과
- **테이블 생성:** 900ms (30초 목표 대비 33배 여유)

---

## 성능 지표

| 항목 | 결과 | 목표 | 달성도 |
|------|------|------|--------|
| 핸드 평가 (100만 건) | 550ms | 3초 이내 | ✅ 6.0배 |
| 처리량 | 1.8M hands/sec | 300K hands/sec | ✅ 6.0배 |
| 테이블 생성 | 900ms | 30초 이내 | ✅ 33배 |
| 메모리 (테이블) | 240KB | — | ✅ Two Plus Two 대비 130배 절약 |
| 테스트 커버리지 | 47개 | — | ✅ 모두 통과 |

---

## 코드 리뷰 반영 사항

### 방어적 검증 강화
- `evaluate5Cards` 입력 길이 검증 추가
- `LookupTableEvaluator` non-null assertion 제거
- 에러 메시지 명시화

### 주석 개선
- `freqToCards` 수트 배정 안전성 근거 (5+ 동일 수트 불가능)
- `Deck.reset()` 동작 및 position 초기화 명시
- 점수 인코딩 및 SCORE_BASE 상수 설명

### 빌드 도구 마이그레이션
- `vitest.workspace.ts` → `package.json` vitest.projects 마이그레이션

---

## 아키텍처 및 확장성

### HandEvaluator 인터페이스를 통한 다형성

모든 평가기 구현체가 동일한 인터페이스를 따르므로, 나중에 교체 가능:

```typescript
interface HandEvaluator {
  evaluate(cards: Card[]): HandResult;
}
```

**향후 교체 가능:**
- 현재: TypeScript 룩업 테이블
- 2단계: Two Plus Two trie (필요 시)
- 3단계: Rust → WASM (성능 병목 발생 시)

### 게임 변형 확장 경로

- **오마하:** Card[], HandResult 동일 — evaluate 로직만 변경 필요
- **숏덱:** Rank enum 범위 변경 (2~A → 6~A) — Card 계산 재정의

---

## 다음 단계 (2단계 예정)

| 범위 | 상세 | 기술 |
|------|------|------|
| 게임 플로우 | 프리플랍 → 플랍 → 턴 → 리버 | TypeScript |
| 베팅 엔진 | Fold/Check/Call/Raise 액션 처리 | State machine |
| 팟 계산 | 메인팟 + 사이드팟 분배 | 수학 검증 |
| 테이블 | 2~9인 (9-max) 지원 | GameTable 클래스 |

---

## 전체 로드맵

| 단계 | 범위 | 기술 | 상태 |
|------|------|------|------|
| **1단계** | 카드 덱 + 룩업 테이블 핸드 평가기 | TypeScript, pnpm, Vitest | ✅ 완료 |
| **2단계** | 게임 플로우 + 베팅 엔진 | TypeScript | 예정 |
| **3단계** | WebSocket 서버 + Unity 클라이언트 연동 | Node.js + Socket.io, Protobuf | 예정 |
| **4단계** | 로비, 인증, DB, 토너먼트 | PostgreSQL, Redis, AWS | 예정 |

---

## 빌드 및 테스트

### 설치
```bash
pnpm install
```

### 전체 테스트 실행
```bash
pnpm vitest run
```

### 특정 패키지 테스트
```bash
pnpm vitest run packages/hand-evaluator/
```

### 벤치마크 실행
```bash
pnpm vitest run packages/hand-evaluator/tests/benchmark.test.ts
```

---

## 주요 학습 내용

1. **테이블 설계의 트레이드오프:** 메모리 vs 캐시 효율성
2. **점수 인코딩:** 단일 숫자로 족보 및 키커 정보 통합
3. **TypeScript 타입 시스템:** 정수 기반 Card 타입의 메모리 효율성
4. **Vitest 워크스페이스:** 멀티 패키지 프로젝트 관리
5. **벤치마크 설계:** 성능 목표 설정 및 검증

---

## 라이선스

[TBD]

---

**작성자:** Leo P  
**최종 커밋:** 30fc052  
**검증 일자:** 2026-04-18
