# [결함] 저장소가 잠시 멈추면 핸드 기록의 행동이 빠진 채로 남는 문제

## 심각도(제안)

S3 - 게임과 칩에는 영향이 없습니다. 기록을 쓰는 순간에 저장소가 멈춰야 생기지만, 빠진 기록은 저장소가 돌아와도 채워지지 않고 조회로는 빠진 것을 알 수 없습니다.

## 찾은 곳

핸드 기록이 서버를 다시 켤 때까지 실패하던 문제(Issue 34)의 재확인 중에, 저장소를 멈춘 동안 진행한 판의 기록을 세다가 찾음

## 환경과 커밋

- 커밋: `496af2f064d3993d1d574579cc9b46a9625fc875`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)

## 재현 순서

저장소 맨 위에서 개발용으로 켭니다.

```bash
docker compose -f compose.dev.yaml up -d --wait
POKER_HAND_PAUSE_MS=0 POKER_BOT_DELAY_MS=0 sbt server/run
```

아래를 `partial.mjs`로 저장하고 다른 터미널의 저장소 맨 위에서 `node partial.mjs`로 실행합니다. 봇과 하는 판 30개를 시작하고, 저장소를 8초 멈췄다가 풀고, 판이 모두 끝난 뒤 화면이 받은 행동 수와 기록의 행동 수를 비교합니다. 1~2분 걸립니다.

```js
// 저장소 맨 위에서: node handlog_partial.mjs   (서버는 POKER_HAND_PAUSE_MS=0 POKER_BOT_DELAY_MS=0 으로 켬)
import { execSync } from 'node:child_process';
const B = process.env.BASE ?? 'http://127.0.0.1:8080', sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const dc = (x) => execSync(`docker compose -f compose.dev.yaml ${x} cassandra`, { stdio: 'ignore' });
const get = async (u) => { for (;;) { const r = await fetch(B + u).catch(() => null); if (r?.ok) return r.json(); await sleep(500); } };
const rooms = await Promise.all(Array.from({ length: 30 }, async () => {
  const { code, token } = await (await fetch(B + '/api/rooms', { method: 'POST', body: '{"nickname":"a","quick":true}' })).json();
  const room = { code, seen: {}, done: false }, ws = new WebSocket(`${B.replace('http', 'ws')}/ws/rooms/${code}`); ws.onopen = () => ws.send(JSON.stringify({ type: 'hello', token }));
  ws.onmessage = ({ data }) => { const m = JSON.parse(data), h = m.hand; if (m.type === 'ping') ws.send('{"type":"pong"}'); if (!h) return; room.done = m.finished;
    if (h.over) room.seen[h.number] = h.events.filter((e) => e.type === 'action').length; // 화면이 받은 그 핸드의 행동 수
    if (h.legal) { const z = h.legal.bet ?? h.legal.raiseTo; ws.send(JSON.stringify({ type: 'act', hand: h.number, turn: h.turn, action: z ? (h.legal.bet ? 'bet' : 'raise') : 'call', ...(z && { amount: z.max }) })); } }; // 올인해서 일찍 탈락하고 봇끼리 진행
  return room; }));
await sleep(1500); dc('pause'); await sleep(8000); dc('unpause');
for (let i = 0; i < 60 && !rooms.every((r) => r.done); i++) await sleep(1000); await sleep(1500);
let hands = 0, bad = 0;
for (const r of rooms) for (const [n, want] of Object.entries(r.seen)) { hands++; const got = (await get(`/api/rooms/${r.code}/hands/${n}/actions`)).actions.length; if (got !== want) { bad++; console.log(`${r.code} 핸드 ${n}: 기록의 행동 ${got}개, 실제 ${want}개`); } }
console.log(`핸드 ${hands}개 가운데 행동이 빠진 핸드 ${bad}개`); process.exit(0);
```

## 기대 결과와 기준

모든 핸드에서 행동 수가 같습니다.

- 설계서의 저장 항목: 핸드가 끝나면 분석용 표 `hand_summary`(핸드마다 한 줄)와 `hand_actions`(행동마다 한 줄)에 쓴다. 이 기록으로 칩 총합 재검산과 시간 초과 비율 등을 분석한다.

## 실제 결과

- 첫 번째 실행: 핸드 7,548개 가운데 9개, 두 번째 실행: 7,449개 가운데 6개에서 행동의 일부나 전부가 빠졌습니다.
- 그 핸드도 `GET /api/rooms/{code}/hands` 목록에는 정상으로 있습니다. `…/hands/{n}/actions`는 200이고 행동이 모자랍니다.
- 저장소가 돌아온 뒤에도 채워지지 않습니다. 서버 로그에는 `핸드 기록을 쓰지 못했습니다`가 남습니다.
- 게임 자체의 이벤트는 모두 저장돼 있고 판은 끝까지 진행됩니다.

## 증거

위 스크립트를 두 번 돌린 결과입니다. 몇 개가 빠지는지는 멈춘 순간에 따라 다릅니다.

## 원인

`HandLog.scala`의 `CassandraHandLog.write`가 요약을 먼저 쓰고 행동을 하나씩 차례로 씁니다. 중간에 하나가 실패하면 나머지를 쓰지 않습니다. `TournamentActor.scala`의 `Msg.Logged`는 실패를 로그로만 남기고 다시 쓰지 않습니다. 같은 핸드를 두 번 써도 결과가 같게 되어 있으므로 다시 써도 안전합니다.
