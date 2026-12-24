# 09. 토너먼트 (기능 7)

2026-12-25.

- **시킨 것:** R04, R21, R22, 레벨과 순위. 전체 지시: [prompts/03-engine.md](prompts/03-engine.md)
- **AI의 결과:** 시간을 넘기는 명령 `Advance`와 `LevelClock`, 순위 이벤트 `PlayersRanked`. 핸드의 레벨은 `StartHand`가 시계에서 읽고, 시작 레벨과 레벨 시간은 `SeatPlayers`에 넣습니다.
- **AI가 정한 것:** 시간 단위는 밀리초입니다. 마지막 레벨에서는 번호를 더 올리지 않고 남은 시간만 다시 돕니다. 토너먼트가 끝나면 시계를 멈춥니다. 시작할 때 칩이 0인 자리는 순위를 매기지 않습니다.
- **구현한 모델:** Claude Sonnet 5.6. 커밋의 `Co-Authored-By` 줄은 지시서에 정한 이름을 따르므로 실제 구현 모델과 다릅니다.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과. 무작위 핸드는 미확인.
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
