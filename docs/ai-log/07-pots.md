# 07. 팟과 사이드팟 (기능 5)

2026-12-25.

- **시킨 것:** R12, R13. 전체 지시: [prompts/03-engine.md](prompts/03-engine.md)
- **AI의 결과:** 상태를 바꾸지 않는 계산 `Pots.uncalled`(돌려줄 금액)와 `Pots.build`(메인팟부터 차례로). 핸드 진행에 붙이는 일은 기능 6에서 합니다.
- **AI가 정한 것:** 층은 폴드하지 않은 사람이 낸 금액으로 나눕니다. 그래서 가져갈 수 있는 사람이 같은 팟은 생기지 않습니다. 폴드한 사람이 가장 높은 층보다 많이 낸 경우는 룰북에 없지만, 칩의 합을 지키려고 마지막 팟에 넣습니다.
- **구현한 모델:** Claude Sonnet 5.6. 커밋의 `Co-Authored-By` 줄은 지시서에 정한 이름을 따르므로 실제 구현 모델과 다릅니다.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과. 무작위 핸드는 미확인.
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
