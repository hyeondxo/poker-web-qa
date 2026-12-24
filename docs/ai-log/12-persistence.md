# 12. 행동 저장과 복구 (기능 10)

2026-12-25.

- **시킨 것:** 이벤트를 Cassandra에 저장한 뒤에만 상태를 바꾸고, 껐다 켜도 핸드 중간에서 이어지며, 끝난 핸드를 분석용 표에 씁니다. 전체 지시: [prompts/11-server-and-web.md](prompts/11-server-and-web.md)
- **AI의 결과:** Pekko Persistence(typed)와 Cassandra 플러그인 2.0.0(Pekko 2.0.0용이라 버전을 낮추지 않음), 버전이 있는 JSON 직렬화, 핸드마다 스냅샷, `hand_summary`·`hand_actions`.
- **AI가 정한 것:** 흐른 시간은 다음 핸드 전뿐 아니라 행동을 저장할 때도 `Advance`로 넣어, 꺼져도 레벨 시간이 덜 사라지게 했습니다. 스냅샷을 읽으려고 engine의 `GameState`, `HandState`, `Secrets` 생성자를 공개했습니다(룰 코드는 그대로).
- **구현한 모델:** Claude Sonnet 5.6.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과(메모리 저장소). 실제 Cassandra에서는 방을 만들고 서버를 다시 켜 같은 방이 읽히는 것을 확인.
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
