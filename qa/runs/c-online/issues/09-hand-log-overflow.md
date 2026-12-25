# [결함] 빠른 판이 많으면 저장소가 정상이어도 핸드 기록이 버려지는 문제

## 심각도(제안)

S3 - 봇 판을 한꺼번에 빠르게 돌리면 핸드 기록의 약 4분의 1이 영구히 빠집니다. 이 기록으로 하려는 봇 승률 같은 분석이 틀어집니다. 앞 커밋에는 없던 문제입니다. 게임과 이벤트에는 영향이 없고, 기본 빠르기로 몇 판을 할 때는 생기지 않습니다.

## 찾은 곳

핸드 기록의 행동이 빠지던 문제(Issue 47)의 재확인. 서버를 껐을 때 빠지는 양이 예상보다 많아 판의 수를 늘려 보다가 찾음

## 환경과 커밋

- 커밋: `3fc49ebf7021d2d6b3c441fac6e0502a7f3c23ab`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64, 코어 14개), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)

## 재현 순서

저장소 맨 위에서 봇 지연 없이 켭니다.

```bash
docker compose -f compose.dev.yaml up -d --wait
POKER_HAND_PAUSE_MS=0 POKER_BOT_DELAY_MS=0 sbt server/run
```

아래를 `overflow.mjs`로 저장하고 다른 터미널에서 `node overflow.mjs`로 실행합니다. 봇과 하는 판 150개를 끝까지 돌린 뒤, 기록이 더 늘지 않을 때까지 기다려 빠진 핸드를 셉니다. 저장소를 멈추거나 서버를 끄지 않습니다. 1~2분 걸립니다.

```js
const B = 'http://127.0.0.1:' + (process.env.PORT ?? 8080), sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const rooms = await Promise.all(Array.from({ length: 150 }, async () => {
  const { code, token } = await (await fetch(B + '/api/rooms', { method: 'POST', body: '{"nickname":"a","quick":true}' })).json(), room = { code, last: 0, done: false };
  const ws = new WebSocket(`${B.replace('http', 'ws')}/ws/rooms/${code}`); ws.onopen = () => ws.send(JSON.stringify({ type: 'hello', token }));
  ws.onmessage = ({ data }) => { const m = JSON.parse(data), h = m.hand; if (m.type === 'ping') ws.send('{"type":"pong"}'); if (!h) return; room.done = m.finished; if (h.over) room.last = h.number;
    if (h.legal) { const z = h.legal.bet ?? h.legal.raiseTo; ws.send(JSON.stringify({ type: 'act', hand: h.number, turn: h.turn, action: z ? (h.legal.bet ? 'bet' : 'raise') : 'call', ...(z && { amount: z.max }) })); } }; // 올인해 일찍 탈락하고 봇끼리 진행
  return room; }));
for (let i = 0; i < 90 && !rooms.every((r) => r.done); i++) await sleep(1000);
let before = -1, have = 0; // 기록이 더 늘지 않을 때까지 기다린다
while (have !== before) { before = have; await sleep(5000); have = 0; for (const r of rooms) have += (await (await fetch(`${B}/api/rooms/${r.code}/hands`)).json()).hands.length; }
const all = rooms.reduce((a, r) => a + r.last, 0); console.log(`끝난 핸드 ${all}개 가운데 기록에 없는 핸드 ${all - have}개`); process.exit(0);
```

## 기대 결과와 기준

기록에 없는 핸드가 0개입니다. 설계서의 저장 항목은 핸드가 끝나면 분석용 표 `hand_summary`와 `hand_actions`에 쓰고, 그 기록으로 칩 총합 재검산과 자리에 따른 봇 승률의 치우침을 분석한다고 정합니다.

## 실제 결과

| 커밋 | 판 | 끝난 핸드 | 기록에 없는 핸드 |
|---|---|---|---|
| `3fc49eb` | 150 | 38,913 | 8,619 |
| `3fc49eb` | 150 | 42,906 | 10,512 |
| `3fc49eb`(위 스크립트) | 150 | 45,281 | 12,679 |
| `3fc49eb` | 60 | 19,926 | 0 |
| 앞 커밋 `496af2f` | 150 | 40,345 | 0 |

- 기다려도 채워지지 않습니다. 목록에서 번호가 건너뛰는 것으로만 알 수 있습니다.
- 서버 로그에 `쓰지 못한 핸드가 10000개라 새 핸드 기록은 버립니다`가 한 번이 아니라 한 실행에 1,800~2,200줄 남습니다.
- 버려지지 않는 양에서도 기록이 늦습니다. 판 30개를 3초쯤 돌리면 방마다 마지막 여러 핸드가 아직 쓰이지 않은 상태입니다.

## 증거

세 번 돌려 모두 빠졌고, 같은 조건의 앞 커밋은 한 번 돌려 빠지지 않았습니다.

## 원인

- `RetryingHandLog`는 핸드를 한꺼번에 16개까지만 쓰고, 핸드 하나의 행동은 하나씩 차례로 씁니다. 핸드가 끝나는 속도가 이보다 빠르면 메모리에 쌓입니다.
- 쌓인 것이 `capacity`(10,000개)를 넘으면 저장소가 정상이어도 새 핸드를 버립니다.
- 로그가 되풀이되는 것은 쓰기가 하나 성공할 때마다 `dropping`이 거짓으로 돌아가기 때문입니다.
