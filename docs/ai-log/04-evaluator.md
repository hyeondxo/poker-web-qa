# 04. 족보 판정 (기능 2)

2026-12-25.

- **시킨 것:** 7장에서 가장 높은 5장을 고르고(R16), 비교할 수 있는 값과 족보 이름을 돌려준다. 전체 지시: [prompts/03-engine.md](prompts/03-engine.md)
- **AI의 결과:** `HandEvaluator.evaluate`(5~7장). 21가지 조합을 모두 만들지 않고 숫자와 무늬의 개수로 바로 판정합니다. `oracle/`은 보지 않았습니다. 로열 플러시는 따로 두지 않고 A가 높은 스트레이트 플러시로 둡니다. 5~7장이 아니거나 같은 카드가 있으면 호출하는 쪽의 오류로 보고 예외를 던집니다.
- **구현한 모델:** Claude Sonnet 5.6. 커밋의 `Co-Authored-By` 줄은 지시서에 정한 이름을 따르므로 실제 구현 모델과 다릅니다.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과(엔진 10개, 서버 2개). 전수 검사와 `oracle/` 대조는 미확인(QA 몫).
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
