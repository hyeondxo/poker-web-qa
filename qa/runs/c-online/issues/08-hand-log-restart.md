# [결함] 핸드가 빠르게 이어지는 서버를 끄면 마지막 몇 핸드가 기록에서 빠지는 문제

## 심각도(제안)

S4 - 기본 빠르기에서는 생기지 않았고, 지연을 없앤 설정에서만 생깁니다. 게임과 이벤트에는 영향이 없습니다. 다만 봇 판을 빠르게 돌려 기록을 분석할 때는 빠진 핸드가 남습니다.

## 찾은 곳

구현하면서 알려진 문제로 적은 "저장소가 멈춘 동안 서버까지 다시 켜지면 못 쓴 핸드가 빠짐"을 재현하다가, 저장소가 정상이어도 생기는 것을 찾음

## 환경과 커밋

- 커밋: `3fc49ebf7021d2d6b3c441fac6e0502a7f3c23ab`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)

## 재현 순서

1. 저장소 맨 위에서 지연 없이 켭니다.

   ```bash
   docker compose -f compose.dev.yaml up -d --wait
   POKER_HAND_PAUSE_MS=0 POKER_BOT_DELAY_MS=0 sbt server/run
   ```

2. 아래를 `restart.mjs`로 저장하고 다른 터미널에서 `node restart.mjs`로 실행합니다. 봇과 하는 판 30개를 시작합니다.
3. "판이 도는 중입니다"가 나오면 3초쯤 뒤 서버를 `Ctrl+C`로 끄고 같은 명령으로 다시 켭니다. 빠진 핸드가 출력됩니다.

```js
const B = 'http://127.0.0.1:' + (process.env.PORT ?? 8080), sleep = (ms) => new Promise((r) => setTimeout(r, ms)), up = () => fetch(B + '/api/config').then((r) => r.ok, () => false);
const rooms = await Promise.all(Array.from({ length: 30 }, async () => {
  const { code, token } = await (await fetch(B + '/api/rooms', { method: 'POST', body: '{"nickname":"a","quick":true}' })).json(), room = { code, seen: new Set() };
  const ws = new WebSocket(`${B.replace('http', 'ws')}/ws/rooms/${code}`); ws.onerror = () => {}; ws.onopen = () => ws.send(JSON.stringify({ type: 'hello', token }));
  ws.onmessage = ({ data }) => { const m = JSON.parse(data), h = m.hand; if (m.type === 'ping') ws.send('{"type":"pong"}'); if (h?.over) room.seen.add(h.number);
    if (h?.legal) ws.send(JSON.stringify({ type: 'act', hand: h.number, turn: h.turn, action: h.legal.check ? 'check' : 'call' })); };
  return room; }));
console.log('판이 도는 중입니다. 지금 서버를 끄고(Ctrl+C) 같은 명령으로 다시 켜세요.');
while (await up()) await sleep(100); while (!(await up())) await sleep(500);
for (const r of rooms) await fetch(`${B}/api/rooms/${r.code}`); await sleep(5000); // 방을 다시 열고 기다린다
let all = 0, lost = 0;
for (const r of rooms) { const have = new Set((await (await fetch(`${B}/api/rooms/${r.code}/hands`)).json()).hands.map((h) => h.hand)), gone = [...r.seen].filter((n) => !have.has(n)); all += r.seen.size; lost += gone.length; if (gone.length) console.log(`${r.code}: 마지막 핸드 ${Math.max(...r.seen)}, 빠진 핸드 ${gone}`); }
console.log(`끝난 핸드 ${all}개 가운데 빠진 핸드 ${lost}개`); process.exit(0);
```

## 기대 결과와 기준

끝난 핸드가 모두 목록에 있습니다.

- 설계서의 저장 항목: 핸드가 끝나면 분석용 표 `hand_summary`와 `hand_actions`에 쓴다. 이 기록으로 칩 총합 재검산과 시간 초과 비율 등을 분석한다.
- `server/README.md`: 서버를 다시 켜면 못 쓴 핸드는 사라지지만, 방마다 마지막 핸드는 방이 다시 열릴 때 다시 쓴다.

## 실제 결과

| 저장소 | 서버를 끈 방법 | 핸드 사이, 봇 지연 | 끝난 핸드 | 빠진 핸드 |
|---|---|---|---|---|
| 정상 | 정상 종료 | 0, 0 | 1,532 | 46(판 30개 중 24개) |
| 정상 | 강제 종료 | 0, 0 | 1,527 | 68(25개) |
| 멈춤 | 강제 종료 | 0, 0 | 1,723 | 22(18개) |
| 멈춤 | 강제 종료 | 0, 0 | 1,326 | 13(12개) |
| 멈춤 | 강제 종료 | 4초, 0 | 239 | 0 |
| 멈춤 | 강제 종료 | 기본(4초, 1~2초), 두 번 | 253 | 0 |
| 정상 | 강제 종료 | 기본(4초, 1~2초) | 119 | 0 |

- 오래 돌릴수록 더 빠집니다. 위 스크립트로 두 번 돌렸을 때는 1,400개 중 223개, 2,039개 중 233개였습니다.
- 앞 커밋 `496af2f`에서도 정상 종료 때 2,636개 중 4개가 빠졌습니다. 같은 조건의 이번 커밋은 2,683개 중 143개입니다.
- 강제 종료 한 번(2,898개)에서는 빠지지 않았습니다. 끈 순간에 쌓인 양에 따라 다릅니다.
- 빠진 것은 방마다 마지막 핸드들입니다. 문서와 달리 **마지막 핸드도 빠집니다.** 방을 다시 연 뒤 5초가 지나도 채워지지 않습니다.
- 목록에 있는 핸드의 행동은 모자라지 않습니다. 빠진 번호는 목록에서 알아볼 수 있습니다.

## 증거

지연이 없는 조건에서 여덟 번 가운데 일곱 번 빠졌고, 핸드 사이가 4초인 조건 네 번에서는 한 번도 빠지지 않았습니다.

## 원인

- `RetryingHandLog`가 아직 쓰지 못한 핸드를 메모리에만 둡니다. 서버를 정상으로 끌 때도 남은 것을 쓰고 끝내지 않습니다.
- 다시 켤 때 `TournamentActor`가 마지막 핸드를 다시 쓰지만, `HandRecord.of`는 지금 핸드가 끝난 상태일 때만 값을 줍니다. 다음 핸드가 이미 시작됐으면 바로 앞 핸드는 다시 쓰지 않습니다. 기본 설정에서는 핸드 사이가 4초라 그 전에 쓰기가 끝납니다.
- 쓰기가 밀리는 까닭은 "빠른 판이 많으면 저장소가 정상이어도 핸드 기록이 버려지는 문제"와 같습니다. 그것을 고치면 빠지는 양은 줄지만, 끌 때 남은 것을 쓰지 않는 문제는 남습니다.
- 이벤트에는 모두 남아 있으므로 거기서 다시 만들 수 있습니다.
