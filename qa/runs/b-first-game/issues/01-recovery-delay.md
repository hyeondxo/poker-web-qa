# [결함] 저장소가 돌아온 뒤에도 약 1분 동안 방을 쓸 수 없는 문제

## 심각도(제안)

S2 - 재접속 실패. 칩과 행동은 맞지만, 저장소가 정상인데도 게임을 이어 갈 수 없습니다.

## 찾은 곳

묶음 테스트(저장과 복구)

## 환경과 커밋

- 커밋: `451a22ecc190c0020c77a0563876d099139c91b7`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)
- Playwright 1.66.1의 Chromium과 WebKit 27.2

## 재현 순서

README대로 Cassandra와 서버를 켜고, 저장소 맨 위에서 bash로 아래를 실행합니다.

```bash
B=http://127.0.0.1:8080
new() { curl -s -o /dev/null -w '%{http_code}\n' -m 10 -X POST -H 'content-type: application/json' -d '{"nickname":"a"}' $B/api/rooms; }
new                                     # 200
docker compose pause cassandra
for i in 1 2 3 4 5 6; do new & done; wait
sleep 9                                 # 멈춘 시간은 모두 14초쯤
docker compose unpause cassandra
docker compose exec -T cassandra cqlsh -e 'select release_version from system.local'   # 바로 답함
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do new; sleep 6; done
```

진행 중인 판에서 확인하려면, 판 네 개를 시작해 멈춘 동안 저마다 행동을 하나씩 보내고 20초 뒤에 다시 켭니다.

## 기대 결과와 기준

설계서 5절: 저장 결과를 알 수 없으면 액터를 멈추고 **저장된 기록으로 되살린 뒤 화면을 다시 맞춘다.**

저장소가 다시 답하면 방도 곧 되살아나야 합니다. 문서에 초 단위의 기준은 없습니다. 10초만 멈췄을 때는 6초 안에 돌아왔으므로 그 정도를 기대합니다.

## 실제 결과

Cassandra는 1초 안에 답하는데, 방 만들기는 약 1분 동안 계속 500입니다.

| 멈춘 방법과 시간 | 다시 켠 뒤 쓸 수 있게 된 때 |
|---|---|
| `pause` 10초, 진행 중인 판 4개 | 6초 |
| `pause` 14초, 위의 `curl` 재현 | 50초에도 500, 56초에 200 |
| `pause` 20초, 진행 중인 판 4개 | 네 판 모두 63초 |
| `stop` 뒤 `up --wait`, 진행 중인 판 4개 | 네 판 모두 42초(Cassandra가 정상 상태가 된 때부터) |

- 그동안 행동을 보낸 판은 HTTP 조회가 500이고, 새 WebSocket 접속에도 `state`가 오지 않습니다. 열려 있던 연결은 끊기지 않지만 아무것도 받지 못합니다.
- 멈춘 동안 아무 행동도 없던 방은 조회가 됩니다.
- 돌아온 뒤의 상태는 어긋나지 않습니다. `pause`에서는 멈춘 동안 보낸 행동이 한 번만 처리됐습니다. `stop`에서는 그 행동이 저장되지 않아 같은 차례(번호 1)로 돌아왔고, 다시 행동해야 합니다.
- 서버 로그에는 다시 켠 뒤에도 `Exception during recovery from snapshot ... Circuit Breaker is open; calls are failing fast`가 되풀이됩니다.

## 증거

위의 표는 네 번의 실행 결과입니다. 원본은 `evidence/recover-10s.txt`, `recover-20s.txt`, `recover-stop.txt`, `recover-curl.txt`입니다.

## 원인

추측: 되살릴 때 읽는 스냅샷 저장소의 차단기(circuit breaker)가 서버 전체에 하나입니다. Pekko의 기본값은 실패 5번이면 열리고 60초 뒤에 다시 시도합니다(`snapshot-store`의 `reset-timeout = 60s`). `application.conf`에 이 값을 바꾼 곳이 없습니다.
