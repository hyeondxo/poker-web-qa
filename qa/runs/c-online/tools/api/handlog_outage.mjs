// 저장소를 멈췄다 켜는 동안 핸드 기록과 게임이 어떻게 되는지 잰다(Issue 47). 봇 판 30개(넷째 인자로 바꿈), 지연 0의 서버에서 돌린다.
// 사용법: node handlog_outage.mjs <서버 주소> <compose.dev.yaml> <멈춰 둘 초, 0이면 멈추지 않음(비교)> [판 수]
import { execFileSync } from 'node:child_process';
import { Server, sleep } from './client.mjs';
const [B, compose, secs, count = 30] = process.argv.slice(2), srv = new Server(B), dc = (x) => execFileSync('docker', ['compose', '-f', compose, x, 'cassandra'], { stdio: 'ignore' });
const rooms = await Promise.all(Array.from({ length: +count }, async () => {
  const { code, token } = (await srv.create('a', { quick: true })).json, r = { code, seen: {}, at: {}, states: [], done: false }, ws = new WebSocket(`${B.replace('http', 'ws')}/ws/rooms/${code}`); ws.onopen = () => ws.send(JSON.stringify({ type: 'hello', token }));
  ws.onmessage = ({ data }) => { const m = JSON.parse(data), h = m.hand; if (m.type === 'ping') ws.send('{"type":"pong"}'); if (!h) return; r.done = m.finished; r.states.push(Date.now());
    if (h.over) { r.seen[h.number] = h.events.filter((e) => e.type === 'action').length; r.at[h.number] ??= Date.now(); }
    if (h.legal) { const z = h.legal.bet ?? h.legal.raiseTo; ws.send(JSON.stringify({ type: 'act', hand: h.number, turn: h.turn, action: z ? (h.legal.bet ? 'bet' : 'raise') : 'call', ...(z && { amount: z.max }) })); } };
  return r; }));
await sleep(2000);
const n = { 조회: 0, 실패한조회: 0, 목록에있는데행동이모자람: 0, 목록에없는데행동이일부있음: 0, 목록에아직없음: 0 }; let polling = true;
// 멈춘 동안과 그 뒤에 계속 조회한다. 목록에 있으면 행동이 모두 있어야 하고, 없으면 행동 조회가 비어 있어야 한다.
const poll = (async () => { while (polling) { await Promise.all(rooms.slice(0, 10).map(async (r) => { const want = { ...r.seen }, last = Math.max(0, ...Object.keys(want).map(Number)); if (!last) return;
  await Promise.all([last, last - 1, last - 2].filter((k) => want[k]).map(async (k) => { const before = await srv.hands(r.code).catch(() => null), a = await srv.actions(r.code, k).catch(() => null), after = await srv.hands(r.code).catch(() => null); n.조회++; if (before?.status !== 200 || a?.status !== 200 || after?.status !== 200) { n.실패한조회++; return; }
    const got = a.json.actions.length, had = before.json.hands.some((h) => h.hand === k), has = after.json.hands.some((h) => h.hand === k); if (had && got !== want[k]) n.목록에있는데행동이모자람++; if (!has) { n.목록에아직없음++; if (got) n.목록에없는데행동이일부있음++; } })); })); await sleep(100); srv.http.length = 0; } })();
let t0 = Date.now(), resumed = [], running = rooms.filter((r) => !r.done);
if (+secs) { dc('pause'); await sleep(+secs * 1000); running = rooms.filter((r) => !r.done); dc('unpause'); t0 = Date.now(); }
const limit = Date.now() + 55000; while (Date.now() < limit && !rooms.every((r) => r.done)) await sleep(200);
resumed = running.map((r) => (r.states.find((x) => x > t0 + 5) ?? Infinity) - t0).sort((a, b) => a - b); polling = false; await poll;
const speed = (from, to) => { const live = rooms.flatMap((r) => { const t = Object.values(r.at).filter((x) => x >= t0 + from && x < t0 + to), end = r.done ? r.states.at(-1) : Infinity; return end > t0 + to ? [t.length] : []; }); return live.length ? `${(live.reduce((a, b) => a + b, 0) / live.length / (to - from) * 1000).toFixed(1)}(${live.length}판)` : '없음'; };
const drain = Date.now(); let hands = 0, missing = 0, short = 0, waited = 0; for (;;) { hands = missing = short = 0; for (const r of rooms) { const list = new Set((await srv.hands(r.code)).json.hands.map((h) => h.hand)); for (const k of Object.keys(r.seen)) { hands++; if (!list.has(+k)) missing++; } } if (!missing || waited > 40) break; waited++; await sleep(1000); }
for (const r of rooms) { const ks = Object.entries(r.seen); for (let i = 0; i < ks.length; i += 40) await Promise.all(ks.slice(i, i + 40).map(async ([k, w]) => { if ((await srv.actions(r.code, k)).json.actions.length !== w) short++; })); srv.http.length = 0; }
console.log(`판이 끝난 뒤 기록이 다 채워지기까지(또는 포기까지) ${((Date.now() - drain) / 1000).toFixed(1)}초, 1초마다 물은 횟수 ${waited}`); console.log(`== ${+secs ? `${secs}초 멈춤` : '멈추지 않음(비교)'}: 판 ${count}개, 끝난 판 ${rooms.filter((r) => r.done).length}, 핸드 ${hands}, 목록에서 빠진 핸드 ${missing}, 행동이 모자란 핸드 ${short}`);
if (+secs) console.log(`저장소가 돌아온 때 진행 중이던 판 ${running.length}개가 이어지기까지: 중앙 ${resumed[resumed.length >> 1]}ms, 가장 늦은 판 ${resumed.at(-1)}ms`);
console.log(`그때부터 한 판의 1초당 핸드 수: 0~2초 ${speed(0, 2000)}, 2~4초 ${speed(2000, 4000)}, 4~8초 ${speed(4000, 8000)}`); console.log('도는 동안의 조회', JSON.stringify(n)); process.exit(0);
