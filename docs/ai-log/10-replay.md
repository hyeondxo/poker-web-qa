# 10. 시나리오 재생 (기능 8)

2026-12-25.

- **시킨 것:** `docs/scenario-format.md`의 파일을 엔진에서 재생하고 5절의 기록을 JSON으로 냅니다. 전체 지시: [prompts/03-engine.md](prompts/03-engine.md)
- **AI의 결과:** 새 모듈 `scenario/`와 명령 `sbt "scenario/run <파일> [기록 파일]"`. JSON 라이브러리는 ujson 4.4.3이고 engine에는 넣지 않았습니다.
- **AI가 정한 것:** 모르는 칸과 엔진이 흉내 낼 수 없는 상황(자리 비움, 접속한 사람 0명, 서버 전용 사건)은 무시하지 않고 오류로 알립니다. 차례 제한 시간이 아직 없어 `turnRemainingSec`은 `null`입니다. 핸드가 끝난 뒤의 상태에는 그 핸드의 자리, 보드, 손패를 그대로 적습니다. `showOrder`와 `mucked`는 올인이 없는 쇼다운에만 값이 있습니다.
- **구현한 모델:** Claude Sonnet 5.6. 커밋의 `Co-Authored-By` 줄은 지시서에 정한 이름을 따르므로 실제 구현 모델과 다릅니다.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과. 형식 문서 6절의 예시를 재생 명령으로 돌려 600 환불을 확인. 무작위 핸드는 미확인.
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
