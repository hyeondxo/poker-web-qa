# server

Pekko HTTP 서버입니다. 룰은 `engine` 모듈만 계산하고, 서버는 방과 접속, 저장, 봇을 맡습니다.

```bash
docker compose -f compose.dev.yaml up -d --wait   # 저장소 맨 위에서. 개발용 Cassandra(127.0.0.1:9042, 메모리 2GB 제한)
sbt server/run                                    # http://localhost:8080
docker compose down                               # 끄기. 데이터는 볼륨에 남고 `down -v`로 지움
```

화면까지 한 번에 켜는 Docker 실행(`docker compose up`)은 [README](../README.md)에 있습니다.

| 환경 변수 | 기본 | 뜻 |
|---|---|---|
| `POKER_PORT` | 8080 | 서버 포트(Docker에서는 바깥에 여는 포트) |
| `POKER_HOST` | `127.0.0.1` | 듣는 주소. Docker 이미지는 `0.0.0.0` |
| `POKER_WEB_DIR` | 없음 | 빌드한 화면의 폴더. 있으면 `/`, `/t/<코드>`, `/assets`를 냄. Docker 이미지는 `/app/web` |
| `POKER_PUBLIC_HOST`, `POKER_PUBLIC_PORT` | 없음, 서버 포트 | 초대 링크와 QR에 쓸 노트북의 주소와 포트. `GET /api/config`의 `publicUrl` |
| `POKER_HAND_PAUSE_MS` | 4000 | 공개가 끝난 뒤 다음 핸드까지의 시간(밀리초). 3500보다 작으면 3500. 0이면 공개 시간도 기다리지 않고 바로 |
| `POKER_CASSANDRA` | `127.0.0.1:9042` | Cassandra 주소 |
| `POKER_TEST_CONFIG` | 없음 | 테스트 모드를 켜는 설정 파일. `server/test-mode.conf`. 아래 "테스트 모드" |
| `POKER_BOT_DELAY_MS` | `1000-2000` | 봇이 행동하기 전의 시간(밀리초). `0`이면 바로 |

## 방 (HTTP)

본문과 응답은 JSON입니다. 방 코드는 영문 대문자와 숫자 6자(0, O, 1, I 제외)이고 대소문자를 가리지 않습니다.

| 요청 | 본문 | 성공 응답 |
|---|---|---|
| `POST /api/rooms` | `nickname`, `levelMinutes`(1·3·5, 기본 3), `quick`(기본 `false`) | `code`, `seat`, `token` |
| `POST /api/rooms/{code}/join` | `nickname` | `code`, `seat`, `token` |
| `POST /api/rooms/{code}/commands` | `token`, `type`, `seat`(`removeBot`에만) | `{}` |
| `GET /api/rooms/{code}` | 없음 | `code`, `started`, `levelMinutes`, `host`, `seats`(`seat`, `nickname`, `bot`) |

- `quick`은 사람 1명과 봇 3명으로 곧바로 시작합니다.
- `type`은 `addBot`, `removeBot`, `start`, `leave`입니다. `leave`는 시작 전에는 자리를 비우고, 시작 뒤에는 "나가기"(ON10)입니다. `addBot`, `removeBot`, `start`는 방장만 합니다.
- 닉네임은 앞뒤 빈칸을 뺀 1~10자(유니코드 코드 포인트로 셈)이고, 보이는 글자가 하나는 있어야 합니다. 빈칸, 폭 없는 글자, 채움 글자만으로 된 이름은 거절하고, 글자를 U+200D로 묶은 이모지는 받습니다. 같은 방에서 대소문자를 가리지 않고 겹치면 거절합니다. 봇의 이름은 `봇1`, `봇2`, …입니다.
- `token`은 128비트 난수(16진수 32자)이고 이 응답에서 한 번만 나옵니다. 서버에는 해시만 둡니다.

실패하면 `{"error": "코드"}`를 돌려줍니다.

| 코드 | 상태 | 뜻 |
|---|---|---|
| `BAD_REQUEST` | 400 | 형식이 틀림 |
| `INVALID_LEVEL` | 400 | 레벨 시간이 1·3·5분이 아님 |
| `INVALID_NICKNAME` | 400 | 닉네임이 1~10자가 아니거나 보이는 글자가 없음 |
| `INVALID_TOKEN` | 401 | 그 방의 자리 토큰이 아님 |
| `NOT_HOST` | 403 | 방장이 아님 |
| `ROOM_NOT_FOUND` | 404 | 없는 방 |
| `DUPLICATE_NICKNAME`, `ROOM_FULL`, `ALREADY_STARTED`, `NOT_ENOUGH_PLAYERS`, `NOT_BOT` | 409 | 지금 할 수 없음 |
| `RESULT_UNKNOWN` | 500 | 방이나 저장소가 제때 답하지 않아 처리했는지 알 수 없음. 거절이 아니며, 저장소가 돌아온 뒤에 처리될 수 있음. 조회에서는 지금 읽지 못했다는 뜻 |

## 저장과 복구

- 토너먼트 하나를 액터 하나가 맡고(`persistenceId`는 `tournament|방 코드`), 이벤트를 저장한 뒤에만 상태를 바꿉니다. 저장에 실패하면 답하지 않고 액터를 다시 켜 저장된 기록으로 되살립니다.
- 이벤트와 스냅샷은 `v`(형식 버전)가 있는 JSON입니다. 지금 버전은 3이고(테스트 모드의 `preset` 추가) 1과 2의 기록을 그대로 읽습니다. 핸드가 끝날 때마다 스냅샷을 남깁니다. 블라인드 표나 형식을 바꾸면 버전을 올려야 옛 기록이 같게 읽힙니다.
- 저장소가 죽으면 저널과 스냅샷의 차단기(circuit breaker)가 열려 저장소에 보내지 않고, 1초마다 하나만 보내 봅니다. 액터는 200ms에서 2초까지 간격을 두고 다시 되살리고, 드라이버는 최대 2초 간격으로 다시 붙습니다(`application.conf`). 그래서 저장소가 다시 답하면 몇 초 안에 방이 돌아옵니다.
- 되살린 방은 누군가 그 방 코드로 다시 물어볼 때 켜집니다. 레벨 시간은 마지막으로 저장한 값부터 이어 가고, 꺼져 있던 시간은 세지 않습니다.
- 흐른 시간은 행동과 다음 핸드를 저장할 때 함께 넣습니다. 핸드의 레벨은 시작할 때 정합니다(R04).

## 제한 시간과 자리 비움 (ON01~ON04)

- 사람의 차례는 30초이고, 다 쓰면 그 사람의 추가 시간(토너먼트마다 60초)을 이어 씁니다. 둘 다 쓰면 체크할 수 있으면 체크, 아니면 폴드합니다. 시간은 서버의 시계로만 재고, 시간이 끝난 뒤에 받은 행동은 `TOO_LATE`입니다.
- 시간 초과가 자기 차례에 두 번 이어지면 자리 비움이 됩니다. 사이에 직접 행동하면 0부터 다시 셉니다. 자리 비움이면 차례가 오는 즉시 체크나 폴드하고, `return`을 보내거나 다시 접속(`hello`)하면 풀립니다. 카드는 계속 받고 블라인드도 냅니다.
- 흐른 시간(`turnSpent`), 서버가 대신한 행동(`timedOut`, `awayActed`), 직접 한 행동(`chose`), 복귀(`returned`)를 저장합니다. 저장 형식의 버전은 위 "저장과 복구"의 설명처럼 지금 3이고, 1의 기록은 새 값이 처음 값인 것으로 읽습니다.

## 끊김, 재접속, 두 탭, 멈춤 (ON05~ON11)

- 서버는 5초마다 `ping`을 보내고, 화면의 `pong`(또는 `hello`, `act`)이 15초 동안 없으면 끊김입니다. 연결이 닫혀도 15초가 지나야 표시합니다. 차례의 시간은 끊겨도 흐릅니다. 게임을 시작한 때에는 모두 접속한 것으로 보고 15초를 기다립니다.
- 다시 접속하면 같은 자리의 상태를 그대로 받고 자리 비움이 풀립니다.
- 같은 자리는 마지막에 새로 연 탭 하나만 씁니다. 앞 탭은 `replaced`를 받고, 그 뒤의 행동은 `REPLACED_TAB`입니다. 앞 탭이 `order`를 들고 다시 접속해도 가져가지 못합니다. 번호는 서버의 시각이라 서버를 다시 켜도 뒤에 연 탭이 큽니다.
- `leave`(시작 뒤)는 자리 비움이 되고 누른 순간부터 접속하지 않은 것입니다.
- 탈락하지 않은 사람(올인한 사람 포함, 봇과 구경하는 사람 제외)이 있는데 아무도 접속해 있지 않으면 멈춥니다. 봇도 다음 핸드도 진행하지 않고 시간도 흐르지 않습니다. 서버를 다시 켠 판도 멈춘 채로 시작합니다. 돌아오면 그 차례의 30초를 새로 세고, 레벨 시간과 추가 시간은 저장된 값부터 잇습니다. 30분이 지나면 순위 없이 중단합니다.
- 서버를 다시 켠 판의 30분은 누군가 그 방을 처음 다시 부른 때부터 셉니다(방은 요청이 와야 되살아남). 멈춘 채로 서버를 껐다면 저장된 멈춘 때부터 셉니다.
- 시작하지 않은 방은 접속한 화면과 요청이 30분 동안 없으면 정리해 `ROOM_NOT_FOUND`가 됩니다. 화면이 없고 할 일이 없는 방(없는 방, 끝난 방)의 액터는 10초 뒤에 끕니다.
- 저장하는 이벤트: `wentAway`, `paused`(`at`), `resumed`, `aborted`, `closed`. 접속 여부는 저장하지 않습니다.

## 핸드 기록

끝난 핸드를 `poker.hand_summary`(핸드마다 한 줄)와 `poker.hand_actions`(행동마다 한 줄)에 씁니다. 같은 핸드를 두 번 써도 같습니다. 덱과 손패는 쓰지 않습니다.

- 쓰기는 게임과 따로라 게임을 막거나 늦추지 않습니다. 행동을 모두 쓴 뒤에 요약을 쓰고, 요약이 없는 핸드는 목록에 없으며 행동 조회도 빈 목록입니다. 방금 끝난 핸드는 잠깐 보이지 않을 수 있습니다.
- 쓰지 못한 핸드는 서버 메모리에 두고 될 때까지 다시 씁니다. 저장소가 답하지 않는 동안에는 0.5~2초 간격으로 하나만 보내 보고, 되면 16개씩 이어 씁니다.
- 메모리에는 10,000핸드까지만 둡니다. 핸드 기록의 원본은 저널의 이벤트라, 넘친 핸드는 방 코드와 마지막 핸드 번호만 기억했다가 저널에서 다시 만들어 채웁니다.
- **서버를 끄면**(정상이든 강제든) 메모리의 못 쓴 핸드는 사라지지만, 방이 다시 열릴 때 요약이 없는 핸드를 모두 저널에서 다시 만들어 채웁니다. 끌 때 남은 것을 쓰려고 기다리지 않습니다.
- 채우기는 게임과 따로 뒤에서 하므로 방이 열리는 것을 늦추지 않고, 채워지는 동안에는 목록에 번호가 비어 있을 수 있습니다. 서버 전체에서 한 번에 한 방씩 합니다.
- **끝난 판의 방이 서버를 다시 켠 뒤 열리지 않으면 채워지지 않습니다.** `GET /api/rooms/{code}`나 화면 접속이 방을 엽니다. `hands` 조회만으로는 열리지 않습니다.

| 요청 | 응답 |
|---|---|
| `GET /api/rooms/{code}/hands` | `hands`: `hand`, `level`, `button`, `smallBlind`, `bigBlind`, `board`, `startingStacks`, `stacks`, `bots`, `winners`, `refunds` |
| `GET /api/rooms/{code}/hands/{번호}/actions` | `actions`: `seq`, `seat`, `bot`, `street`, `action`, `amount`(그 라운드에 낸 총액), `paid`, `auto`(서버가 대신한 행동이면 `timeout`·`away`, 아니면 `null`) |

## 저장된 핸드를 시나리오 파일로 뽑기

저장한 이벤트에서 [시나리오 형식](../docs/scenario-format.md)의 파일을 만듭니다. Cassandra만 켜져 있으면 되고 서버는 꺼져 있어도 됩니다. 저장소 맨 위에서 실행하고, 파일 경로도 저장소 맨 위를 기준으로 읽습니다.

```bash
sbt "server/runMain poker.server.exportScenario ABC234 hand.json"    # 끝난 핸드 전부
sbt "server/runMain poker.server.exportScenario ABC234 3 hand.json"  # 1번부터 3번 핸드까지
sbt "scenario/run hand.json record.json"                             # 엔진에서 재생
```

Docker 실행에서는 컨테이너 안에서 뽑습니다.

```bash
docker compose exec -T app java -cp "/app/lib/*" poker.server.exportScenario ABC234 > hand.json
```

- 언제나 **첫 핸드부터** 담습니다. 둘째 핸드부터의 버튼과 블라인드는 앞 핸드에서 정해지고, 형식은 중간 핸드의 죽은 버튼을 적지 못합니다. 결함 보고에는 문제가 난 핸드 번호까지 뽑아 붙입니다.
- 진행 중인 핸드는 번호를 적어야 담고, 그때까지의 행동만 들어갑니다.
- 시간 초과와 자리 비움으로 서버가 대신한 행동은 보통의 `action`으로 적습니다. `advance`는 핸드 사이에만 넣어 레벨이 같게 바뀌게 합니다. 핸드 안의 시간, 접속, 탭은 옮기지 않습니다.
- **파일에는 덱(모든 손패와 보드)이 들어 있습니다.** 진행 중인 판의 파일은 같이 하는 사람에게 보이지 않게 합니다. 끝난 핸드만 뽑아도 덱의 순서는 그 핸드의 것입니다.
- 출력 파일을 빼면 시나리오를 화면에 씁니다. 로그는 표준 오류로 갑니다.

## 테스트 모드 (시나리오 재생)

[시나리오 파일](../docs/scenario-format.md)을 서버에 넣어 재생하고 5절의 기록을 받습니다. 온라인 룰(ON), 접속, 시간, 두 탭, 서버 재시작을 다시 만들 때 씁니다. **일반 실행에서는 `/api/test` 아래의 주소가 모두 404입니다.**

### 켜기

저장소 맨 위에서 실행합니다. 켜지면 화면 위 가운데에 "테스트 모드"가 보입니다. 누구나 덱을 정하고 손패를 읽을 수 있으므로 사람과 게임할 때는 켜지 않습니다.

```bash
POKER_TEST_CONFIG=server/test-mode.conf sbt server/run                          # 개발용 실행
POKER_TEST_CONFIG=server/test-mode.conf docker compose up -d --wait             # Docker 실행
curl -s localhost:8080/api/config    # {"testMode":true,"publicUrl":null}
```

### 넣고 받기

`POST /api/test/scenarios`의 본문에 시나리오 파일을 그대로 넣습니다.

```bash
curl -s --data-binary @server/src/test/resources/scenarios/all-events.json localhost:8080/api/test/scenarios
curl -s --data-binary @시나리오.json "localhost:8080/api/test/scenarios?stopAt=before-call"   # 그 mark에서 멈춤
```

응답:

```json
{
  "code": "ABC234",
  "links": { "1": "/t/ABC234#…", "2": "/t/ABC234#…" },
  "record": { "attempts": { … }, "marks": { … "end": { … } }, "hands": [ … ] }
}
```

- `record`는 형식 문서 5절 그대로입니다. `end`는 마지막 사건(또는 `stopAt`의 `mark`) 뒤의 상태입니다.
- 파일이 잘못됐거나 `action`이 거절되면 400 `{"error":"BAD_SCENARIO","message":"…"}`입니다. 위치와 이유가 들어 있습니다.

`all-events.json`은 모든 사건과 `attempt`의 `tab`, `from`, `token`, `turn`을 한 번씩 씁니다. 예시로 쓰면 됩니다.

### 화면으로 열기

`links`의 주소를 화면 주소 뒤에 붙여 엽니다(Docker 실행은 `http://localhost:8080/t/ABC234#…`, 개발 중에는 `http://localhost:5173/t/ABC234#…`).

- **시계는 첫 화면이 열릴 때까지 멈춰 있습니다.** 연 때부터 실제 시간이 흐르고 봇과 다음 핸드가 움직입니다. `mark`를 보려면 `stopAt`으로 다시 넣습니다.
- 재생을 마친 뒤의 접속은 모두 닫힙니다. 열지 않은 자리는 15초 뒤에 끊김이 됩니다. 여러 자리를 쓰면 곧이어 모두 엽니다.
- 링크를 여는 것은 "다시 접속"이므로 그 자리의 자리 비움이 풀립니다(ON03).
- 덱을 적지 않은 뒤의 핸드(파일에 없는 핸드)는 서버가 섞어서 나눕니다.

### 재생하는 방법

- 사람의 `action`, `attempt`, `connect`, `leave`, `return`은 서버가 자기 자신에게 **WebSocket으로 접속해** 보냅니다. 메시지 해석, 토큰과 차례 확인, 저장이 보통의 게임과 같습니다. 봇의 행동은 게임의 봇처럼 방의 결정 함수를 거쳐 저장합니다.
- 시계는 `advance`로만 움직입니다. 1초씩 나누어 움직이며 접속한 자리는 신호를 보내고, 서버는 그때마다 시간 초과, 끊김, 멈춤, 중단을 살핍니다.
- `serverRestart`는 그 방의 액터를 끄고 메모리의 상태를 버린 뒤 저장된 이벤트에서 되살립니다. 서버 프로세스는 그대로이고 다른 방에는 영향이 없습니다. 뒤에 `connect`를 적어야 다시 접속합니다.
- 접속하지 않은 탭의 `action`, `attempt`, `leave`, `return`은 파일의 잘못으로 알립니다(`disconnect`는 연결은 두고 신호만 끊음).
- `token: "invalid"`는 발급한 적 없는 토큰으로 `hello`를 보내 `INVALID_TOKEN`을 받는 것입니다.
- `from`이 `seat`과 다르면 `from`의 연결이 `act`에 `seat`을 적어 보내고, 서버는 `INVALID_TOKEN`으로 거절합니다. 옛 탭의 행동은 `REPLACED_TAB`입니다.
- 첫 핸드 뒤의 핸드는 멈춰 있으면 누가 돌아와 이어 갈 때 나눕니다.
- 자리는 1~9를 받지만 게임의 화면은 6자리까지를 그리도록 만든 것입니다.

## 실시간 연결 (WebSocket)

주소는 `ws://<서버>/ws/rooms/{code}`입니다. 토큰은 주소에 넣지 않고 첫 메시지로 보냅니다. 메시지는 JSON 글자 메시지이고 한 메시지는 2KB까지입니다. 서버는 15초마다 ping을 보냅니다.

### 보내는 메시지

| `type` | 칸 | 뜻 |
|---|---|---|
| `hello` | `token`, `order`(다시 접속할 때만. 앞서 받은 `welcome`의 값) | 이 연결을 자리에 붙임. `welcome`과 `state`가 옴. 같은 자리의 앞 연결에는 `replaced`가 감 |
| `pong` | 없음 | `ping`의 답. 접속해 있다는 신호 |
| `leave` | 없음 | "나가기" |
| `return` | 없음 | 자리 비움을 풂("돌아오기") |
| `act` | `hand`, `turn`, `action`(`fold`·`check`·`call`·`bet`·`raise`), `amount`(`bet`·`raise`만) | 내 차례의 행동. `hand`와 `turn`은 마지막 `state`의 `hand.number`, `hand.turn`. `amount`는 그 라운드에 낸 총액. 선택으로 `seat`을 적을 수 있고, 이 연결의 자리가 아니면 `INVALID_TOKEN` |

대기실의 조작(봇 넣기, 시작 등)은 위의 HTTP `commands`로 하고, 결과는 `state`로 옵니다.

### 받는 메시지

| `type` | 칸 |
|---|---|
| `state` | 이 자리에서 보이는 전체 상태(아래) |
| `welcome` | `order`. 이 탭의 번호. 클수록 뒤에 연 탭 |
| `ping` | 5초마다 옴. `pong`으로 답함 |
| `replaced` | 같은 자리를 뒤에 연 탭이 가져감. 다시 접속하지 말 것 |
| `rejected` | `reason`, 보낸 `hand`와 `turn` |
| `error` | `reason`(`INVALID_TOKEN`, `ROOM_NOT_FOUND`). 이 연결은 쓸 수 없음 |

거절 이유: `INVALID_TOKEN`(토큰이 없음), `TOO_LATE`(끝난 차례의 번호), `NOT_YOUR_TURN`, `ILLEGAL_ACTION`(그 차례에 할 수 없음), `INSUFFICIENT_CHIPS`(가진 칩보다 큼), `BELOW_MINIMUM`(최소 베팅·레이즈 미달), `REPLACED_TAB`(다른 탭이 가져간 연결이 보낸 행동), `BAD_REQUEST`(형식이 틀림). 여러 이유면 앞의 것이 먼저입니다. 저장 결과를 알 수 없으면 아무것도 보내지 않고, 되살린 뒤 `state`를 다시 보냅니다.

### `state`

| 칸 | 내용 |
|---|---|
| `code`, `you` | 방 코드, 내 자리 |
| `started`, `finished`, `host`, `levelMinutes` | 시작·끝 여부, 방장 자리, 레벨 시간 |
| `paused`, `aborted` | 접속한 사람이 없어 멈춤, 30분이 지나 중단됨. 중단되면 `ranks`는 비어 있음 |
| `seats` | 자리마다 `seat`, `nickname`, `bot`, `stack`, `bet`(이번 라운드에 낸 금액), `inHand`, `folded`, `cards`(내 손패나 공개한 패, 아니면 `null`), `away`(자리 비움), `connected`(신호가 오는지. 봇은 `null`), `extraMs`(남은 추가 시간. 봇은 `null`) |
| `ranks` | 순위가 정해진 자리. `{"3": 4}`는 3번 자리가 4위 |
| `level` | `number`, `remainingMs`(보낸 때 기준), `smallBlind`, `bigBlind`, `next`. 시작 전이면 `null` |
| `hand` | 시작 전이면 `null`. 아래 |

`hand`: `number`, `turn`, `level`, `smallBlind`, `bigBlind`, `button`, `smallBlindSeat`(없으면 `null`), `bigBlindSeat`, `street`, `board`, `pot`(이 핸드에 나온 칩, 끝났으면 0), `pots`(올인이 있을 때만. `amount`, `eligible`), `toAct`, `turnRemainingMs`(차례인 사람의 30초 가운데 남은 시간. 봇의 차례면 `null`), `toCall`, `over`, `legal`, `replay`, `events`.

- `replay`는 핸드가 끝났을 때만 `{"stepMs": 700, "cuts": [...]}`이고 아니면 `null`입니다. `cuts`의 값 `i`는 `events`의 앞 `i`개까지 보여 주고 `stepMs`를 쉰다는 뜻입니다. 다음 핸드는 `cuts`의 수 × `stepMs`에 `POKER_HAND_PAUSE_MS`(3500보다 작으면 3500)를 더한 시간이 지난 뒤에 시작합니다.

- `toCall`은 내 차례가 아직 오지 않은 자리가 콜하려면 더 내야 하는 칩입니다(없으면 0). 내 차례이거나, 폴드·올인했거나, 카드를 받지 않았거나, 핸드가 끝났으면 `null`입니다. 화면의 미리 고르기에 씁니다.

- `legal`은 내 차례일 때만 `{"fold", "check", "callTo", "bet": {"min","max"} | null, "raiseTo": {...} | null}`이고 아니면 `null`입니다. 금액은 모두 그 라운드의 총액입니다.
- `events`는 이 핸드에서 일어난 일을 차례대로 담습니다. `blind`(`seat`, `blind`, `amount`), `action`(`seat`, `action`, `amount`, `paid`, `auto`(`timeout`·`away`·`null`). `amount`는 핸드 기록 API처럼 그 행동 뒤에 그 라운드에 낸 총액이라 콜은 맞춘 총액, 폴드와 체크는 이미 낸 금액(없으면 0)), `street`(`street`, `cards`), `refund`(`seat`, `amount`), `reveal`(`hands`), `show`(`seat`, `cards`), `muck`(`seat`), `award`(`pot`, `amount`, `winners`), `end`.
- 올인 뒤의 공개, 남은 보드, 분배는 한 번의 `state`에 함께 옵니다. 화면은 `events`로 차례대로 보여 줍니다.
- 덱, 남의 손패(공개 전이나 버린 패), 토큰은 어떤 메시지에도 없습니다. 보이는 정보를 고르는 곳은 `SeatView` 하나입니다.

## 봇

- 손패와 보드의 강도, 콜에 필요한 금액, 시드가 있는 난수로 행동합니다. LLM은 쓰지 않습니다.
- 입력은 자기 자리의 `state`(`SeatView`)뿐이라 남의 손패와 덱을 알 수 없습니다. 난수는 방의 시드, 핸드, 차례, 자리로 정해져 서버를 다시 켜도 같은 행동입니다.
- 사람이 모두 탈락하면 봇의 지연과 핸드 사이의 시간을 0으로 두고 끝까지 진행합니다. 마지막 사람이 탈락한 핸드 뒤에는 결과를 볼 시간을 한 번 둡니다.
- 접속한 사람이 없어 멈춘 판에서는 봇도 행동하지 않습니다.
