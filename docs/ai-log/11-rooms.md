# 11. 방과 자리 (기능 9)

2026-12-25.

- **시킨 것:** 방 만들기와 입장, 자리와 토큰, 방장, 봇 넣고 빼기, 시작과 혼자 바로 시작. 전체 지시: [prompts/11-server-and-web.md](prompts/11-server-and-web.md)
- **AI의 결과:** 순수한 방 상태(`Room`)와 이벤트, 토너먼트 액터, HTTP API([server/README.md](../../server/README.md)).
- **AI가 정한 것:** 방 코드는 6자. 자리 토큰은 해시만 둡니다. 닉네임은 대소문자를 가리지 않고 겹침을 봅니다. 대기실의 조작은 HTTP이고 실시간 전달은 기능 11입니다.
- **구현한 모델:** Claude Sonnet 5.6.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과(서버 테스트 6개).
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
