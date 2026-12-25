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

## 휴대폰 화면

너비 700px 이하에서는 위에 핸드·블라인드 정보, 가운데 세로 테이블, 아래에 폭을 채운 버튼을 둡니다. 375px 세로부터 맞추고, 화면이 아주 낮으면 가리지 않고 스크롤합니다. 요소와 이름은 넓은 화면과 같습니다.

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
| `test-mode` | "테스트 모드" 표시. 테스트 모드로 켠 서버에서만 모든 화면의 위 가운데에 보임 |
| `offline`, `fatal-error` | 서버에 다시 접속하는 중, 이 링크를 쓸 수 없음 |
| `replaced`, `reopen-here` | 같은 자리를 다른 탭에서 열어 물러난 화면, "이 탭에서 이어 하기"(누르면 새로 연 탭이 됨) |

테이블:

| 이름 | 뜻 |
|---|---|
| `table` | 테이블 화면. `data-hand`는 핸드 번호, `data-turn`은 차례 번호 |
| `hand-number`, `previous-hand-number` | 왼쪽 위의 현재·이전 핸드 번호 |
| `blinds`, `next-blinds`, `level-time`, `players-left` | 오른쪽 위의 블라인드, 다음 블라인드, 레벨의 남은 시간(`분:초`), 남은 인원 |
| `board`, `board-card-<0~4>` | 보드. 카드의 `data-card`는 `As`, `Td` 같은 값 |
| `pot`, `side-pots`, `pot-<0부터>` | 팟 합계(이번 라운드에 낸 칩 포함, 핸드가 끝나면 0), 올인이 있을 때 나뉜 팟 |
| `seat-<자리>` | 자리. 차례면 `data-acting="true"` |
| `seat-name-<자리>`, `seat-stack-<자리>` | 닉네임(내 자리는 뒤에 `(나)`), 스택 |
| `seat-cards-<자리>` | 손패 두 장. 안의 카드마다 `data-card`(뒷면은 없음). 폴드했거나 받지 않았으면 요소가 없음 |
| `seat-status-<자리>` | `폴드`, `올인`, `자리 비움`, 탈락한 자리의 `N위` 또는 `탈락`. 해당 없으면 요소가 없음 |
| `seat-bet-<자리>` | 이번 라운드에 낸 금액. 0이면 요소가 없음 |
| `time-bar-<자리>` | 차례인 사람의 이름표 아래 막대(봇의 차례에는 없음). `data-seconds`는 남은 초(30초를 다 쓰면 남은 추가 시간) |
| `extra-time-<자리>` | 추가 시간의 초록 원(남은 초). 내 자리와, 지금 추가 시간을 쓰는 자리에만 있음 |
| `action-log` | 지금 핸드의 행동 기록. `data-hand`는 핸드 번호, 줄마다 `li` |
| `action-log-toggle` | 기록 창 펼치기·접기. 너비 700px 이하에서만 접히고(처음은 접힘, `aria-expanded`), 접힌 줄은 화면에 보이지 않음. 넓은 화면에서는 늘 보이며 눌리지 않음 |
| `seat-offline-<자리>` | `끊김`. 신호가 끊긴 사람의 자리에만 있음 |
| `unit-toggle` | 칩과 BB 표시 전환 |
| `table-leave` | "나가기". 누르면 자리 비움이 되고 첫 화면으로 감 |
| `paused` | 접속한 사람이 없어 멈춤(구경하는 사람에게 보임). 행동 영역 위에 있음 |
| `seat-won-<자리>` | 끝난 핸드에서 받은 금액(`+금액`) |
| `dealer-button` | 딜러 버튼. `data-seat`는 자리 번호 |
| `finished`, `aborted` | 결과 화면(행동 버튼 자리). 끝남(제목은 `닉네임 우승`), 중단됨. 둘 다 `new-tournament`가 있음 |
| `result-row-<자리>` | 결과의 한 줄. `data-rank`는 순위(중단됨에는 없음). 1위부터이고 함께 탈락해 같은 순위면 `공동 N위` |
| `new-tournament` | 첫 화면으로 |

시간 막대와 추가 시간은 상태를 받은 뒤 흐른 시간을 빼서 그리고, 멈췄거나 중단된 판에서는 멈춥니다. 행동 기록은 상태에 든 지금 핸드의 사건만 적습니다.

금액은 `1,800`처럼 쉼표를 넣어 씁니다. 올인 뒤의 남은 보드와 분배는 0.7초 간격으로 차례대로 보여 주고, 그동안 온 상태는 그 뒤에 보여 줍니다.

행동 버튼과 금액 고르기(버튼은 내 차례에만 있음):

| 이름 | 뜻 |
|---|---|
| `action-bar` | 행동 영역 |
| `return-button` | "돌아오기". 내 자리가 자리 비움일 때만 있음 |
| `action-fold`(F1) | 폴드. 체크할 수 있으면 없음 |
| `action-check`, `action-call`(F2) | 체크, 콜. 콜에 적힌 금액은 더 낼 칩 |
| `action-bet`, `action-raise`(F3) | 벳, 레이즈. 적힌 금액은 이번 라운드의 총액. 올릴 수 없으면 없음 |
| `preset-min`, `preset-half`, `preset-three-quarter`, `preset-pot`, `preset-all-in` | 최소, 1/2, 3/4, 팟, 올인. 금액만 바꾸고 보내지는 않음 |
| `amount-input` | 금액(쉼표 없음). `data-min`, `data-max`는 서버가 준 범위. 범위를 벗어난 채 포커스를 옮기면 가까운 끝 값이 됨 |
| `amount-slider`, `amount-minus`, `amount-plus` | 슬라이더, 빅 블라인드만큼 줄이기와 늘리기 |
| `amount-hint` | 넣은 금액이 범위를 벗어남(벳·레이즈 버튼이 꺼짐) |
| `rejection` | 서버가 행동을 거절함. `data-reason`은 거절 코드 |

미리 고르기(내 차례가 아직 오지 않았고 행동할 수 있을 때만 있음):

| 이름 | 뜻 |
|---|---|
| `pre-actions` | 미리 고르기 영역 |
| `pre-fold`, `pre-check-fold`, `pre-call` | 폴드, 체크/폴드, 콜(금액). 고른 것은 `aria-pressed="true"`. 내 차례가 오면 바로 보냄. 폴드도 체크할 수 있으면 체크(R11) |

`pre-call`은 더 낼 금액이 있을 때만 있고, 금액이 바뀌면 풀립니다. 고른 것은 핸드나 스트리트가 바뀌어도 풀립니다.

표시 단위는 왼쪽 위의 `unit-toggle`(`aria-pressed="true"`면 BB)로 바꿉니다. BB는 소수 첫째 자리까지 반올림하고 정수면 소수점이 없습니다(`12.8BB`). 블라인드, 금액 입력(`amount-input`)과 범위 안내, 서버로 보내는 값은 늘 칩입니다. 새로고침하면 칩으로 돌아옵니다.

행동을 보낸 뒤에는 새 상태나 거절이 올 때까지 버튼이 꺼집니다.
