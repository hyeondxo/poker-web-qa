# 03. 카드와 셔플 (기능 1)

2026-12-25. 엔진의 첫 구현입니다.

- **시킨 것:** 카드, 52장 덱, 난수를 밖에서 받는 Fisher-Yates 셔플. 전체 지시: [prompts/03-engine.md](prompts/03-engine.md)
- **AI의 결과:** `Card`, `Rank`, `Suit`, `Deck`. 기본 순서는 시나리오 형식 3절의 순서(2c 2d 2h 2s … As)로 정했습니다. 셔플은 난수 함수 `Int => Int`(0 이상 bound 미만)를 받습니다.
- **구현한 모델:** Claude Sonnet 5.6. 커밋의 `Co-Authored-By` 줄은 지시서에 정한 이름을 따르므로 실제 구현 모델과 다릅니다.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과(엔진 4개, 서버 2개). 셔플의 치우침은 확인하지 않았습니다(QA의 통계 검사 몫).
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
