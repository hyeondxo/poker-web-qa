# [결함] 막 켠 서버에 시나리오를 한꺼번에 많이 넣으면 모두 실패하는 문제

## 심각도(제안)

S4 - 테스트 모드에서만 생기고, 하나씩 넣거나 다시 넣으면 됩니다. 다만 시나리오 파일이 멀쩡한데 "파일이 잘못됨"으로 답해 원인을 오해하기 쉽습니다.

## 찾은 곳

온라인 룰 시나리오 48개를 막 켠 테스트 모드 서버에 동시에 넣다가 찾음

## 환경과 커밋

- 커밋: `496af2f064d3993d1d574579cc9b46a9625fc875`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)
- 컴퓨터의 코어 14개

## 재현 순서

**서버를 막 켠 상태**여야 합니다. 시나리오를 하나라도 성공시켰으면 서버를 다시 켭니다. 저장소 맨 위에서 켭니다.

```bash
docker compose -f compose.dev.yaml up -d --wait
POKER_TEST_CONFIG=server/test-mode.conf sbt server/run
```

다른 터미널에서 bash로 실행합니다.

```bash
S='{"formatVersion":1,"name":"p","seats":[{"seat":1,"stack":3000},{"seat":2,"stack":3000}],"button":1,"level":2,"hands":[{"deck":[],"events":[{"type":"action","seat":1,"action":"fold"}]}]}'
many() { for i in $(seq 48); do curl -s -o /dev/null -w '%{http_code}\n' -d "$S" localhost:8080/api/test/scenarios & done | sort | uniq -c; }
many                                                       # 막 켠 뒤
curl -s -d "$S" localhost:8080/api/test/scenarios | cut -c1-80   # 하나만
many                                                       # 하나가 성공한 뒤
```

## 기대 결과와 기준

세 번 모두 200입니다. `server/README.md` "넣고 받기"에서 400 `BAD_SCENARIO`는 파일이 잘못됐거나 `action`이 거절됐을 때의 답입니다. 이 파일은 맞고, 동시에 넣지 말라는 설명도 없습니다.

## 실제 결과

- 막 켠 뒤의 48개는 모두 400 `BAD_SCENARIO` "서버가 WebSocket으로 답하지 않습니다"입니다.
- 그 뒤 하나를 넣으면 200이고, 다시 48개를 동시에 넣으면 모두 200입니다.
- 막 켠 서버에 4개나 12개를 동시에 넣으면 모두 200, 24개를 넣으면 16개가 400입니다.

## 증거

서버를 새로 켜며 여러 번 돌려 같은 결과였습니다.

## 원인

추측: 재생은 답을 기다리는 동안 스레드를 하나씩 차지합니다(`TestBench`, `HttpServer.testApi`). 막힘 전용 스레드는 16개입니다. 재생이 이 스레드를 모두 차지하면, 재생이 자기 서버에 처음 WebSocket으로 접속할 때 필요한 주소 조회도 같은 스레드를 기다리다 서로 막히는 것으로 보입니다. 한 번 성공하면 조회 결과가 남아 생기지 않습니다. 스레드를 직접 들여다보고 확인하지는 않았습니다.
