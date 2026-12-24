# server

Pekko HTTP 서버입니다. 룰은 `engine` 모듈만 계산하고, 서버는 방과 접속, 저장, 봇을 맡습니다.

```bash
sbt server/run    # http://localhost:8080, 포트는 POKER_PORT로 변경
```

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
