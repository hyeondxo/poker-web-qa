# web

React 화면입니다. 룰은 계산하지 않고 서버가 보낸 상태만 그립니다.

```bash
pnpm install --frozen-lockfile
pnpm dev     # http://localhost:5173. 서버(저장소 맨 위에서 sbt server/run)가 켜져 있어야 함
pnpm lint && pnpm typecheck && pnpm test && pnpm build
```

개발 서버가 `/api`와 `/ws`를 `127.0.0.1:8080`의 서버로 전달합니다. 서버 포트를 바꿨으면 `POKER_PORT`를 같은 값으로 주고 켭니다.

## 주소

| 주소 | 화면 |
|---|---|
| `/` | 첫 화면 |
| `/t/<방 코드>` | 초대 링크. 닉네임을 넣고 들어감 |
| `/t/<방 코드>#<토큰>` | 내 자리. 시작 전에는 대기실, 시작 뒤에는 테이블. 새로고침해도 같은 자리 |

## data-testid

`<자리>`는 자리 번호(1~6)입니다.

| 이름 | 뜻 |
|---|---|
| `tab-new`, `tab-quick`, `tab-join` | 첫 화면의 탭(새 토너먼트, 바로 시작, 코드로 입장) |
| `nickname-input`, `code-input`, `level-select` | 닉네임, 방 코드, 레벨 시간(값 `1`·`3`·`5`) |
| `home-submit`, `home-error`, `home-link` | 만들기·입장 버튼, 거절 이유, 첫 화면으로 |
| `invite-code` | 초대 링크로 들어온 방의 코드 |
| `lobby`, `room-code`, `lobby-error`, `waiting-host` | 대기실, 방 코드, 거절 이유, 방장을 기다린다는 글 |
| `lobby-seat-<자리>`, `lobby-name-<자리>` | 대기실의 자리 줄, 그 자리의 닉네임(빈자리면 없음) |
| `add-bot-<자리>`, `remove-bot-<자리>` | 봇 추가(빈자리), 봇 빼기. 방장에게만 보임. 봇은 번호가 가장 작은 빈자리에 앉음 |
| `invite-qr`, `invite-url`, `copy-invite`, `copy-result` | 초대 QR 코드, 직접 복사할 주소, 복사 버튼, 복사 결과 |
| `start-button`, `leave-button` | 시작(방장), 나가기(시작 전) |
| `offline`, `fatal-error` | 서버에 다시 접속하는 중, 이 링크를 쓸 수 없음 |
| `game-started` | 게임이 시작됨(테이블 화면이 생기기 전의 임시 글) |
