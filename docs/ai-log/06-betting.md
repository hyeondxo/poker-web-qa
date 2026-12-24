# 06. 베팅과 레이즈 (기능 4)

2026-12-25.

- **시킨 것:** R06~R11. 할 수 있는 행동과 최소·최대 금액, 거절 이유. 전체 지시: [prompts/03-engine.md](prompts/03-engine.md)
- **AI의 결과:** `Bet`·`Raise` 행동, `Betting.legalActions`, 거절 이유 `NotYourTurn`·`IllegalAction`·`InsufficientChips`·`BelowMinimum`. 레이즈할 수 있는지는 R10, R08, R07 순서로 봅니다.
- **AI가 정한 것:** 0 이하의 금액은 시나리오 형식이 코드를 정하지 않아 `BelowMinimum`으로 거절합니다. R11의 미리 고른 폴드를 체크로 바꾸는 일은 화면 쪽 기능이라, 엔진은 폴드를 거절하기만 합니다.
- **구현한 모델:** Claude Sonnet 5.6. 커밋의 `Co-Authored-By` 줄은 지시서에 정한 이름을 따르므로 실제 구현 모델과 다릅니다.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과(엔진 30개, 서버 2개). 무작위 핸드는 미확인.
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
