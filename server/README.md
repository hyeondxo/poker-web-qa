# server

Pekko HTTP 서버입니다. 룰은 `engine` 모듈만 계산하고, 서버는 방과 접속, 저장, 봇을 맡습니다.

```bash
docker compose up -d --wait   # 저장소 맨 위에서. 개발용 Cassandra(127.0.0.1:9042, 메모리 2GB 제한)
sbt server/run                # http://localhost:8080
docker compose down           # 끄기. 데이터는 볼륨에 남고 `down -v`로 지움
```

| 환경 변수 | 기본 | 뜻 |
|---|---|---|
| `POKER_PORT` | 8080 | 서버 포트 |
| `POKER_HAND_PAUSE_MS` | 4000 | 핸드가 끝난 뒤 다음 핸드까지의 시간(밀리초). 0이면 바로 |
| `POKER_CASSANDRA` | `127.0.0.1:9042` | Cassandra 주소 |

## 방 (HTTP)

본문과 응답은 JSON입니다. 방 코드는 영문 대문자와 숫자 6자(0, O, 1, I 제외)이고 대소문자를 가리지 않습니다.

| 요청 | 본문 | 성공 응답 |
|---|---|---|
| `POST /api/rooms` | `nickname`, `levelMinutes`(1·3·5, 기본 3), `quick`(기본 `false`) | `code`, `seat`, `token` |
| `POST /api/rooms/{code}/join` | `nickname` | `code`, `seat`, `token` |
| `POST /api/rooms/{code}/commands` | `token`, `type`, `seat`(`removeBot`에만) | `{}` |
| `GET /api/rooms/{code}` | 없음 | `code`, `started`, `levelMinutes`, `host`, `seats`(`seat`, `nickname`, `bot`) |

- `quick`은 사람 1명과 봇 3명으로 곧바로 시작합니다.
- `type`은 `addBot`, `removeBot`, `start`, `leave`입니다. `leave`는 시작 전에만 됩니다. `addBot`, `removeBot`, `start`는 방장만 합니다.
- 닉네임은 앞뒤 빈칸을 뺀 1~10자이고, 같은 방에서 대소문자를 가리지 않고 겹치면 거절합니다. 봇의 이름은 `봇1`, `봇2`, …입니다.
- `token`은 128비트 난수(16진수 32자)이고 이 응답에서 한 번만 나옵니다. 서버에는 해시만 둡니다.

실패하면 `{"error": "코드"}`를 돌려줍니다.

| 코드 | 상태 | 뜻 |
|---|---|---|
| `BAD_REQUEST` | 400 | 형식이 틀림 |
| `INVALID_LEVEL` | 400 | 레벨 시간이 1·3·5분이 아님 |
| `INVALID_NICKNAME` | 400 | 닉네임이 1~10자가 아님 |
| `INVALID_TOKEN` | 401 | 그 방의 자리 토큰이 아님 |
| `NOT_HOST` | 403 | 방장이 아님 |
| `ROOM_NOT_FOUND` | 404 | 없는 방 |
| `DUPLICATE_NICKNAME`, `ROOM_FULL`, `ALREADY_STARTED`, `NOT_ENOUGH_PLAYERS`, `NOT_BOT` | 409 | 지금 할 수 없음 |

## 저장과 복구

- 토너먼트 하나를 액터 하나가 맡고(`persistenceId`는 `tournament|방 코드`), 이벤트를 저장한 뒤에만 상태를 바꿉니다. 저장에 실패하면 답하지 않고 액터를 다시 켜 저장된 기록으로 되살립니다.
- 이벤트와 스냅샷은 `v`(형식 버전)가 있는 JSON입니다. 핸드가 끝날 때마다 스냅샷을 남깁니다. 블라인드 표나 형식을 바꾸면 버전을 올려야 옛 기록이 같게 읽힙니다.
- 되살린 방은 누군가 그 방 코드로 다시 물어볼 때 켜집니다. 레벨 시간은 마지막으로 저장한 값부터 이어 가고, 꺼져 있던 시간은 세지 않습니다.
- 흐른 시간은 행동과 다음 핸드를 저장할 때 함께 넣습니다. 핸드의 레벨은 시작할 때 정합니다(R04).

## 핸드 기록

끝난 핸드를 `poker.hand_summary`(핸드마다 한 줄)와 `poker.hand_actions`(행동마다 한 줄)에 씁니다. 같은 핸드를 두 번 써도 같습니다. 덱과 손패는 쓰지 않습니다.

| 요청 | 응답 |
|---|---|
| `GET /api/rooms/{code}/hands` | `hands`: `hand`, `level`, `button`, `smallBlind`, `bigBlind`, `board`, `startingStacks`, `stacks`, `bots`, `winners`, `refunds` |
| `GET /api/rooms/{code}/hands/{번호}/actions` | `actions`: `seq`, `seat`, `bot`, `street`, `action`, `amount`(그 라운드에 낸 총액), `paid` |
