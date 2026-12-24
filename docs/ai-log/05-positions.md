# 05. 버튼·블라인드·행동 순서 (기능 3)

2026-12-25.

- **시킨 것:** R01~R03, R05와 ON12의 나누는 순서. 전체 지시: [prompts/03-engine.md](prompts/03-engine.md)
- **AI의 결과:** 엔진의 뼈대 `Engine.decide`·`Engine.apply`, `GameState`, `Positions`, `Betting.toAct`·`toCall`. 차례는 저장하지 않고 상태에서 계산합니다. 손패와 덱은 `Secrets`로 따로 묶었습니다.
- **AI가 정한 것:** 첫 버튼의 무작위 선택은 엔진 밖에서 하고 명령으로 받습니다. 비어 있는 스몰 블라인드 자리도 저장해 다음 버튼으로 씁니다.
- **아직 없는 것:** 베팅과 레이즈(다음 PR), 핸드를 끝내는 팟 분배. 그때까지 한 토너먼트에서 핸드는 하나만 진행됩니다.
- **구현한 모델:** Claude Sonnet 5.6. 커밋의 `Co-Authored-By` 줄은 지시서에 정한 이름을 따르므로 실제 구현 모델과 다릅니다.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과(엔진 22개, 서버 2개). 무작위 핸드는 미확인.
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
