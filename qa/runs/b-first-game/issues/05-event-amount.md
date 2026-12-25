# [결함] 콜 사건에 문서에 적힌 amount 칸이 없는 문제

## 심각도(제안)

S4 - 사소한 모양이나 문구. 게임에는 영향이 없고, 메시지를 읽는 도구가 틀릴 수 있습니다.

## 찾은 곳

묶음 테스트(실시간 전달)

## 환경과 커밋

- 커밋: `451a22ecc190c0020c77a0563876d099139c91b7`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)
- Playwright 1.66.1의 Chromium과 WebKit 27.2

## 재현 순서

1. 사람 2명으로 시작한 방에 WebSocket으로 접속해 `hello`를 보냅니다.
2. 첫 차례인 사람이 `{"type":"act","hand":1,"turn":1,"action":"call"}`을 보냅니다. `hand`와 `turn`은 마지막 `state`의 값입니다.
3. 이어서 온 `state`의 `hand.events`에서 `type`이 `action`인 것을 봅니다.

## 기대 결과와 기준

`server/README.md`의 `state`: `events`의 `action`에는 `seat`, `action`, `amount`, `paid`가 있습니다. 행동에 따라 없을 수 있다는 말은 없습니다.

## 실제 결과

`{"action":"call","type":"action","seat":1,"paid":25}`처럼 `amount`가 없습니다. `fold`와 `check`도 같습니다. `bet`과 `raise`에만 있습니다.

`GET /api/rooms/{code}/hands/{번호}/actions`의 콜에는 `amount`가 있어, 같은 행동을 두 곳에서 다르게 보여 줍니다.

## 증거

받은 사건을 모두 세었습니다. 콜 18,776개, 폴드 34,919개, 체크 69,161개에는 `amount`가 하나도 없고, 벳 5,667개와 레이즈 5,473개에는 모두 있습니다.

## 원인

추측: 화면이 보낸 행동을 그대로 사건으로 바꿉니다. 문서를 고칠지 칸을 넣을지는 정해야 합니다.
