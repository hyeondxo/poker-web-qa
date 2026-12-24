# 13. 실시간 전달 (기능 11)

2026-12-25.

- **시킨 것:** WebSocket, 접속하면 전체 상태, 바뀔 때마다 자기 자리에 보이는 전체 상태, 핸드·차례 번호가 있는 행동, 거절 이유 코드. 전체 지시: [prompts/11-server-and-web.md](prompts/11-server-and-web.md)
- **AI의 결과:** 보이는 정보를 고르는 함수 `SeatView` 하나, `/ws/rooms/{code}`, 되살린 뒤 화면에 다시 보내기.
- **AI가 정한 것:** 토큰은 주소가 아니라 첫 메시지로 받습니다. 핸드의 일(`events`)을 상태에 함께 담아 화면이 차례로 보여 줄 수 있게 했습니다. 같은 자리의 두 번째 탭을 막는 것(ON08)은 다음 묶음입니다.
- **구현한 모델:** Claude Sonnet 5.6.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과. 두 자리의 WebSocket으로 한 핸드를 끝까지 해 받은 모든 메시지에 남의 손패와 덱의 카드가 없는 것을 확인.
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
