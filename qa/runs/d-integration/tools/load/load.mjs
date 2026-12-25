// 부하: 서버 밖의 봇이 WebSocket으로 접속해 행동하고, 행동을 보낸 때부터 그 행동이 반영된 새 상태를 받을 때까지를 잰다. 기준은 criteria.md 7절.
// 사용법: node load.mjs <서버 주소> <테이블 수> <재는 초> <결과 폴더> [준비 초=30] [기록을 읽기 전 초=60] [시드=1]
// 결과: summary.json, latency.csv(보낸 때 ms, 응답 ms), records.jsonl(verify_records.py가 읽음)
import { appendFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { monitorEventLoopDelay } from 'node:perf_hooks';
import { Seat, Server, sleep } from '../api/client.mjs';
const [base, T, seconds, out, warm = 30, rest = 60, seed = 1] = process.argv.slice(2); mkdirSync(out, { recursive: true });
let x = Number(seed) >>> 0 || 1; const rnd = () => { x = (x * 1664525 + 1013904223) >>> 0; return x / 2 ** 32; };
const NOREPLY = 10000, clock = () => performance.now(), t0 = clock(), started = new Date();
const errors = []; const fail = (kind, more) => errors.push({ kind, at: Math.round(clock() - t0), ...more });
const samples = [], tables = [], choice = {}; let acting = true, sockets = 0, maxSockets = 0, live = 0; const levels = []; const setLive = (d) => { live += d; levels.push([clock(), live]); };
/** 체크와 콜을 주로 고르고, 베팅을 받으면 15%쯤 폴드, 8%쯤 최소~3배로 올리고 1%는 올인 */
function choose(L) { const z = L.bet ?? L.raiseTo, k = rnd(); if (z && k < .01) return [L.bet ? 'bet' : 'raise', z.max]; if (z && k < .09) return [L.bet ? 'bet' : 'raise', Math.min(z.max, z.min + Math.floor(rnd() * z.min * 2))]; if (L.fold && !L.check && k < .24) return ['fold']; return [L.check ? 'check' : 'call']; }
const srv = new Server(base); const raw = srv.req.bind(srv); srv.req = async (...a) => { const r = await raw(...a).catch((e) => ({ status: 0, text: e.message })); srv.http.length = 0; if (r.status !== 200) fail('HTTP', { path: a[1].replace(/[A-Z0-9]{6}/, '…'), status: r.status, text: r.text.slice(0, 100) }); return r; };

async function open() {
  const a = (await srv.create('p1', { levelMinutes: 5 })).json, keys = [a.token]; for (let i = 2; i <= 6; i++) keys.push((await srv.join(a.code, 'p' + i)).json.token);
  const t = { code: a.code, seats: keys.map((k) => new Seat(base, a.code, k)), holes: {}, events: {}, boards: {}, problems: [], lastOver: 0, done: false, began: null }; tables.push(t);
  t.seats.forEach((s, i) => { s.pending = null; s.acted = new Set(); s.receive = ((f) => (d) => { s.got = clock(); s.raw.length = 0; f(d); })(s.receive.bind(s)); s.onstate = () => onstate(t, s, i + 1); });
  await Promise.all(t.seats.map(async (s) => { await s.open(); maxSockets = Math.max(maxSockets, ++sockets); s.ws.addEventListener('close', (e) => { sockets--; if (!s.mine) fail('연결 끊김', { code: e.code }); }); await s.until((q) => q.state, 10000, 'hello'); }));
  await srv.cmd(a.code, a.token, 'start'); await Promise.all(t.seats.map((s) => s.until((q) => q.state.hand, 10000, 'start'))); return t;
}
function onstate(t, s, me) {
  const m = s.state, h = m.hand; if (!h) return; if (!t.began) { t.began = clock(); setLive(1); }
  const p = s.pending; if (p && (h.number > p.hand || h.turn > p.turn || h.over)) { clearTimeout(p.timer); s.pending = null; samples.push([p.at, s.got - p.at]); }
  if (m.seats.reduce((a, q) => a + q.stack, 0) + h.pot !== 18000) fail('칩 총합', { hand: h.number });
  const mine = m.seats[me - 1].cards; if (mine) (t.holes[h.number] ??= {})[me] = mine;
  if (h.over && me === 1) { t.lastOver = h.number; t.boards[h.number] = h.board; t.events[h.number] = h.events; for (const e of h.events) { if (e.type === 'action' && e.auto) fail('서버가 대신한 행동', { auto: e.auto }); if (e.type === 'reveal') for (const q of e.hands) (t.holes[h.number] ??= {})[q.seat] = q.cards; if (e.type === 'show') (t.holes[h.number] ??= {})[e.seat] = e.cards; } }
  if (m.finished && !t.done) { t.done = true; t.final = m; setLive(-1); setTimeout(() => shut(t), 300); if (acting) open().catch((e) => fail('새 방', { text: e.message })); }
  const k = `${h.number}:${h.turn}`; if (!h.legal || h.toAct !== me || s.acted.has(k)) return; s.acted.add(k);
  setTimeout(() => {
    if (!acting || s.ws.readyState !== 1) return; const [action, amount] = choose(h.legal); choice[action] = (choice[action] ?? 0) + 1;
    s.pending = { hand: h.number, turn: h.turn, at: 0, timer: setTimeout(() => { s.pending = null; fail('응답 없음', { action }); }, NOREPLY) };
    const body = JSON.stringify({ type: 'act', hand: h.number, turn: h.turn, action, ...(amount === undefined ? {} : { amount }) }); s.pending.at = clock(); s.ws.send(body);
  }, 500 + rnd() * 500);
}
const shut = (t) => { for (const s of t.seats) { for (const r of s.rejected) fail('거절', { reason: r.reason }); for (const r of s.errors) fail('error 메시지', { reason: r.reason }); s.rejected = []; s.errors = []; s.mine = true; s.close(); } };

// 행동을 기다리는 봇이 없어도 테이블이나 한 자리에 15초 동안 새 상태가 없으면 멈춘 것으로 센다(핸드 사이는 8초를 넘지 않음).
setInterval(() => { if (acting) for (const t of tables) if (t.began && !t.done) for (const s of t.seats) if (!s.stalled && s.ws.readyState === 1 && clock() - s.got > 15000) { s.stalled = true; fail('상태가 오지 않음'); } }, 1000);
const lag = monitorEventLoopDelay({ resolution: 5 }); lag.enable();
for (let i = 0; i < +T; i += 10) await Promise.all(Array.from({ length: Math.min(10, T - i) }, () => open().catch((e) => fail('방 만들기', { text: e.message }))));
const ready = clock(); await sleep(warm * 1000); const from = clock(), fromTime = new Date(); lag.reset(); const cpu = process.cpuUsage(); console.log(`재기 시작 ${fromTime.toISOString()}`); await sleep(seconds * 1000); const to = clock(), used = process.cpuUsage(cpu), toolLag = [lag.percentile(95), lag.percentile(99), lag.max].map((v) => +(v / 1e6).toFixed(1));
acting = false; for (const end = clock() + NOREPLY + 500; clock() < end && tables.some((t) => t.seats.some((s) => s.pending));) await sleep(50); await sleep(500); for (const t of tables) if (!t.done || t.seats.some((s) => !s.mine)) shut(t); console.log('재기 끝');
await sleep(rest * 1000);
// 끝난 뒤: 핸드 기록
let hands = 0, missing = 0, wrongSum = 0, extra = 0, auto = 0; writeFileSync(`${out}/records.jsonl`, '');
for (const t of tables) {
  const list = (await srv.hands(t.code)).json?.hands ?? [], nums = list.map((h) => h.hand), actions = {}; missing += Array.from({ length: t.lastOver }, (_, i) => i + 1).filter((n) => !nums.includes(n)).length; extra += nums.length - new Set(nums).size + nums.filter((n) => n > t.lastOver).length;
  for (let i = 0; i < list.length; i += 20) await Promise.all(list.slice(i, i + 20).map(async (h) => { actions[h.hand] = (await srv.actions(t.code, h.hand)).json.actions; auto += actions[h.hand].filter((a) => a.auto).length; if (Object.values(h.stacks).reduce((a, b) => a + b, 0) !== 18000) wrongSum++; })); hands += list.length;
  appendFileSync(`${out}/records.jsonl`, JSON.stringify({ code: t.code, total: 18000, hands: list, actions, holes: t.holes, boards: t.boards, events: t.events, finished: t.done, ranks: t.final?.ranks, lastStacks: t.final && Object.fromEntries(t.final.seats.map((q) => [q.seat, q.stack])) }) + '\n');
}
const window = samples.filter(([at]) => at >= from && at < to), stat = (v) => { v = v.map((q) => q[1]).sort((a, b) => a - b); const p = (q) => v.length ? +v[Math.ceil(q * v.length) - 1].toFixed(1) : null; return { count: v.length, p50: p(.5), p95: p(.95), p99: p(.99), max: p(1) }; };
let below = 0; for (let i = 0; i < levels.length; i++) { const a = Math.max(levels[i][0], from), b = Math.min(levels[i + 1]?.[0] ?? to, to); if (b > a && levels[i][1] < +T) below += b - a; }
const kinds = {}; for (const e of errors) kinds[e.kind] = (kinds[e.kind] ?? 0) + 1;
const result = { 표시: '로컬 결과. 봇도 같은 컴퓨터에서 돈다', started: started.toISOString(), measuredFrom: fromTime.toISOString(), tables: +T, seconds: +seconds, prepareMs: Math.round(ready - t0), warmSeconds: +warm, maxSockets, all: stat(window), perMinute: Array.from({ length: Math.ceil(seconds / 60) }, (_, i) => stat(window.filter(([at]) => at >= from + i * 60000 && at < from + (i + 1) * 60000))), warmup: stat(samples.filter(([at]) => at < from)), choice, roomsMade: tables.length, roomsFinished: tables.filter((t) => t.done).length, belowTargetMs: Math.round(below), errors: errors.length, errorKinds: kinds, errorList: errors.slice(0, 20), hands, missing, extra, wrongSum, autoActions: auto, tool: { cpuPercent: Math.round((used.user + used.system) / 1e4 / seconds), eventLoopDelayMs: { p95: toolLag[0], p99: toolLag[1], max: toolLag[2] } } };
writeFileSync(`${out}/summary.json`, JSON.stringify(result, null, 1)); writeFileSync(`${out}/latency.csv`, 'sent_ms,latency_ms\n' + window.map(([a, l]) => `${(a - from).toFixed(0)},${l.toFixed(2)}`).join('\n') + '\n');
console.log(JSON.stringify({ ...result, errorList: undefined })); process.exit(0);
