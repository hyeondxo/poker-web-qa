# [결함] 일반 실행에서 `/api/test` 주소가 404가 아니라 405로 답하는 문제

## 심각도(제안)

S4 - 테스트 모드의 기능은 닫혀 있어 덱을 정하거나 패를 볼 수 없습니다. 문서에 정한 응답과 다릅니다.

## 찾은 곳

테스트 케이스 SEC-06, Docker로 켠 게임

## 환경과 커밋

- 커밋: `496af2f064d3993d1d574579cc9b46a9625fc875`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)
- `docker compose up -d --wait`의 기본 설정(테스트 모드 꺼짐)

## 재현 순서

저장소 맨 위에서 실행합니다.

```bash
docker compose up -d --wait
curl -s localhost:8080/api/config                                              # {"testMode":false,…}
curl -s -w ' %{http_code}\n' -X POST -d '{}' localhost:8080/api/test/scenarios
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/test/scenarios     # 비교: GET
docker compose down
```

## 기대 결과와 기준

두 요청 모두 404입니다.

- 설계서의 테스트 모드 항목: 서버의 시나리오 기능은 테스트용 설정 파일로 켰을 때만 열리고, 일반 실행에서는 404를 돌려준다.
- `server/README.md` "테스트 모드": 일반 실행에서는 `/api/test` 아래의 주소가 모두 404입니다.

## 실제 결과

- POST는 405 `HTTP method not allowed, supported methods: GET`입니다. GET은 404입니다.
- `/api/test` 아래의 주소와 방법을 바꿔 보낸 336개 가운데 GET 48개만 404이고 나머지 288개는 405입니다. 성공한 요청은 없습니다.
- 화면 폴더(`POKER_WEB_DIR`) 없이 `sbt server/run`으로 켜면 336개가 모두 404입니다. 그래서 개발용 실행에서는 보이지 않습니다.

## 증거

Docker 실행과, 화면 폴더를 준 개발용 실행에서 같은 결과입니다.

## 원인

`server/src/main/scala/poker/server/HttpServer.scala`의 `screen(dir)`이 화면 주소 전체를 `get(...)`으로 감쌉니다. 주소가 맞지 않아도 방법이 GET이 아니면 "방법이 틀림" 거절이 먼저 남고, 다른 경로가 모두 맞지 않으면 이 거절이 405가 됩니다. 주소를 먼저 맞춘 뒤 방법을 보면 404가 됩니다. `/api` 아래의 다른 없는 주소도 같습니다.
