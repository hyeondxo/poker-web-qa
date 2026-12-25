// 핸드 기록이 저널에서 다시 채워질 때 빠짐이 없고 내용이 맞는지 본다(Issue 57, 58). 원래 값은 WebSocket으로 받은 상태와 사건이다.
// 사용법: SERVER_ARGS=<Java 인자 파일> node handlog_fill.mjs <server.sh> <포트> <로그> <compose.dev.yaml> <방식> <판 수> <출력 JSONL>
//   방식 full: 끝까지 돌리고 다 채워질 때까지 기다린다(57). 서버를 멈추지 않는다.
//   방식 restart:<none|pause>:<stop|kill>[:again]: 6초쯤 뒤 서버를 끄고 다시 켜서 방을 연다(58). again이면 채우는 중에 한 번 더 끈다.
//   방식 leave: 끄고 켠 뒤 방의 반만 연다. 열지 않은 방은 채워지지 않는 것이 정한 동작이다.
// 환경 변수: BREAK=1이면 받은 기록 하나를 틀리게 바꿔 비교가 잡는지 본다. KEEP=1이면 끝난 뒤 서버를 끄지 않는다. NOSTART=1이면 켜져 있는 서버를 쓴다.
import { execFileSync } from 'node:child_process';
import { appendFileSync, writeFileSync } from 'node:fs';
import { Server, sleep } from './client.mjs';
const [sh, port, log, compose, how, count, out] = process.argv.slice(2), B = `http://127.0.0.1:${port}`, srv = new Server(B), [mode, store, kill, again] = how.split(':');
const run = (c, ...a) => execFileSync(c, a, { stdio: ['ignore', 'pipe', 'ignore'], encoding: 'utf8', maxBuffer: 1 << 28 }), dc = (x) => run('docker', 'compose', '-f', compose, x, 'cassandra');
const start = () => run('sh', sh, 'start', port, '0', '0', log, process.env.SERVER_ARGS), down = async (k) => { const p = pid(), t = Date.now(); run('sh', sh, k, port); for (;;) { try { process.kill(+p, 0); } catch { return Date.now() - t; } if (Date.now() - t > 90000) throw new Error('서버가 꺼지지 않음'); await sleep(50); } };
const pid = () => run('lsof', '-ti', `tcp:${port}`, '-sTCP:LISTEN').trim();
const mem = (gc) => { const p = pid(); if (gc) run('jcmd', p, 'GC.run'); const used = run('jcmd', p, 'GC.heap_info').match(/used (\d+)K/)[1], rec = run('jcmd', p, 'GC.class_histogram', '-all').match(/(\d+)\s+\d+\s+poker\.server\.HandRecord\s/); return { 힙MB: Math.round(used / 1024), 상주MB: Math.round(run('ps', '-o', 'rss=', '-p', p) / 1024), 메모리의핸드기록: +(rec?.[1] ?? 0) }; };
if (!process.env.NOSTART) start();
const t0 = Date.now(), rooms = await Promise.all(Array.from({ length: +count }, async () => {
  const { code, token } = (await srv.create('a', { quick: true })).json, r = { code, token, seen: {}, holes: {}, at: {}, done: false, last: 0 }, ws = new WebSocket(`${B.replace('http', 'ws')}/ws/rooms/${code}`);
  ws.onerror = () => {}; ws.onopen = () => ws.send(JSON.stringify({ type: 'hello', token }));
  ws.onmessage = ({ data }) => { const m = JSON.parse(data), h = m.hand; if (m.type === 'ping') ws.send('{"type":"pong"}'); if (!h) return; r.done = m.finished; r.state = m; r.last = Math.max(r.last, h.over ? h.number : h.number - 1);
    for (const q of m.seats) if (q.cards?.length) (r.holes[h.number] ??= {})[q.seat] = q.cards;
    for (const e of h.events) if (e.type === 'reveal') for (const q of e.hands) (r.holes[h.number] ??= {})[q.seat] = q.cards; else if (e.type === 'show') (r.holes[h.number] ??= {})[e.seat] = e.cards;
    if (h.over && !r.seen[h.number]) { r.seen[h.number] = { events: h.events, board: h.board, stacks: Object.fromEntries(m.seats.map((q) => [q.seat, q.stack])) }; r.at[h.number] = Date.now(); }
    if (h.legal) { const L = h.legal, z = L.bet ?? L.raiseTo; const allin = mode === 'full' && z; ws.send(JSON.stringify({ type: 'act', hand: h.number, turn: h.turn, action: allin ? (L.bet ? 'bet' : 'raise') : L.check ? 'check' : 'call', ...(allin && { amount: z.max }) })); } };
  return r; }));
const total = () => rooms.reduce((a, r) => a + r.last, 0);
const list = async (r) => { for (;;) { const l = await srv.hands(r.code).catch(() => null); srv.http.length = 0; if (l?.status === 200) return l.json.hands.map((h) => h.hand); await sleep(200); } };
const lost = async (rs) => { let n = 0; const byRoom = []; for (let i = 0; i < rs.length; i += 15) await Promise.all(rs.slice(i, i + 15).map(async (r) => { const have = new Set(await list(r)); let k = 0; for (let h = 1; h <= r.last; h++) if (!have.has(h)) k++; if (k) byRoom.push(r); n += k; })); return { n, rooms: byRoom.length }; };
const missingNow = async (r) => { const have = new Set(await list(r)); return Array.from({ length: r.last }, (_, i) => i + 1).filter((h) => !have.has(h)); };
const wait = async (rs, since, max = 240) => { let l; while ((l = await lost(rs)).n && Date.now() - since < max * 1000) await sleep(200); return { ...l, 초: +((Date.now() - since) / 1000).toFixed(1) }; };
let opened = rooms;
if (mode === 'full') {
  const speeds = []; let prev = 0, at = Date.now();
  for (let i = 0; !rooms.every((r) => r.done) && i < 60; i++) { await sleep(4000); const n = total(), now = Date.now(), live = rooms.filter((r) => !r.done).length; speeds.push(`${((now - t0) / 1000).toFixed(0)}초: 끝난 핸드 ${n}(1초당 ${Math.round((n - prev) / (now - at) * 1000)}, 남은 판 ${live}) ${process.env.NOMEM ? '' : JSON.stringify(mem(false))}`); prev = n; at = now; }
  const end = Date.now(), last = Math.max(...rooms.flatMap((r) => Object.values(r.at))); console.log(speeds.join('\n')); const first = await lost(rooms);
  console.log(`판 ${count}개가 모두 끝남: ${rooms.every((r) => r.done)}, 핸드 ${total()}, 걸린 시간 ${((last - t0) / 1000).toFixed(1)}초, 1초당 ${Math.round(total() / (last - t0) * 1000)}핸드. 끝난 직후 아직 없는 핸드 ${first.n}(방 ${first.rooms})`);
  if (process.env.OLD) { let a = -1, b = first.n; while (a !== b) { a = b; await sleep(5000); b = (await lost(rooms)).n; } console.log(`더 늘지 않을 때 없는 핸드 ${b}`); if (!process.env.KEEP) await down('stop'); process.exit(0); }
  const w = await wait(rooms, end); console.log(`모두 채워지기까지 ${w.초}초, 남은 것 ${w.n}`); await sleep(3000); console.log('끝난 뒤', JSON.stringify(mem(false)), '정리를 시킨 뒤', JSON.stringify(mem(true)));
} else {
  await sleep(6000); if (store === 'pause') { dc('pause'); await sleep(1500); }
  const running = rooms.filter((r) => !r.done).length; const took = await down(kill ?? 'stop'); console.log(`꺼지는 데 ${(took / 1000).toFixed(1)}초`); if (store === 'pause') dc('unpause'); start(); await list(rooms[0]);
  for (const r of rooms) r.gone = await missingNow(r); const before = rooms.reduce((a, r) => a + r.gone.length, 0);
  if (mode === 'leave') opened = rooms.filter((_, i) => i % 2 === 0);
  const open = async () => { const t = Date.now(); await Promise.all(opened.map(async (r) => { for (;;) { const x = await srv.room(r.code).catch(() => null); if (x?.status === 200) return; await sleep(200); } })); return t; };
  let t = await open(); let extra = '';
  if (again) { let l; const t1 = Date.now(); do { await sleep(20); l = await lost(rooms); } while (l.n > before * .7 && Date.now() - t1 < 60000); const n = l.n; await down('kill'); start(); await list(rooms[0]); const now = await lost(rooms); extra = `, 채우는 중에 다시 강제로 끔(그때 남은 핸드 ${n}, 다시 켠 뒤 ${now.n})`; t = await open(); }
  const w = await wait(opened, t); if (store) console.log(`저장소 ${store === 'pause' ? '멈춤' : '정상'}, ${kill === 'kill' ? '강제' : '정상'} 종료${extra}`);
  console.log(`판 ${count}(끌 때 진행 중 ${running}), 끝난 핸드 ${total()}. 다시 켠 뒤 방을 열기 전에 없는 핸드 ${before}(방 ${rooms.filter((r) => r.gone.length).length}). 방 ${opened.length}개를 연 뒤 모두 채워지기까지 ${w.초}초, 남은 것 ${w.n}`);
  if (mode === 'leave') { const rest = rooms.filter((r) => !opened.includes(r)), a = await lost(rest); await sleep(5000); const b = await lost(rest); console.log(`열지 않은 방 ${rest.length}개 가운데 빠진 핸드가 있는 방 ${b.rooms}개, 핸드 ${a.n} → 5초 뒤 ${b.n}`); }
}
// 채운 것과 바로 쓴 것을 저장된 시각으로 나눈다. 재시작에서는 방을 열기 전에 없던 것이 채운 것이다.
// 끝까지 돌린 판에서는 쓰는 차례가 끝난 차례이므로, 0.5초 넘게 뒤에 끝난 핸드보다 1초 넘게 늦게 쓰인 것을 채운 것으로 센다(적게 세는 쪽).
const times = {}; const q = run('docker', 'compose', '-f', compose, 'exec', '-T', 'cassandra', 'cqlsh', '-e', `PAGING OFF; SELECT JSON tournament, hand, writetime(summary) AS w FROM poker.hand_summary WHERE tournament IN (${opened.map((r) => `'${r.code}'`)})`);
for (const l of q.split('\n')) if (l.trim().startsWith('{')) { const x = JSON.parse(l); (times[x.tournament] ??= {})[x.hand] = x.w / 1000; }
const flat = opened.flatMap((r) => Object.keys(r.at).map((h) => ({ r, h: +h, at: r.at[h], w: times[r.code]?.[h] }))).filter((x) => x.w).sort((a, b) => a.at - b.at); const min = Array(flat.length + 1).fill(Infinity); for (let i = flat.length - 1; i >= 0; i--) min[i] = Math.min(min[i + 1], flat[i].w);
let j = 0; for (const [i, x] of flat.entries()) { while (j < flat.length && flat[j].at <= flat[i].at + 500) j++; x.filled = mode === 'full' ? x.w > min[j] + 1000 : x.r.gone.includes(x.h); if (x.filled) (x.r.filled ??= []).push(x.h); }
// 내용 비교: 목록의 요약과 행동을 받은 상태, 사건과 하나씩 맞춘다. 계산기로 다시 하는 것은 출력 파일을 verify_records.py에 넣어서 본다.
const sum = { 핸드: 0, 비교한핸드: 0, 화면이끝을못본핸드: 0, 채운핸드: 0, 목록에없음: 0, 행동수가다름: 0, 내용이다름: 0, 두번나옴: 0, 끝나지않은핸드: 0 }, bad = []; let broken = !process.env.BREAK; writeFileSync(out, '');
const sorted = (o) => JSON.stringify(Object.entries(o).filter(([, v]) => v).sort());
for (const r of opened) {
  const hands = (await srv.hands(r.code)).json.hands, nums = hands.map((h) => h.hand), actions = {}; if (new Set(nums).size !== nums.length) sum.두번나옴++; sum.채운핸드 += r.filled?.length ?? 0;
  // 재시작 뒤에는 판이 이어질 수 있어, 목록을 받은 뒤에 다시 붙어 본 마지막 핸드까지만 있어야 한다.
  const lim = mode === 'full' ? r.last : await new Promise((ok) => { const w = new WebSocket(`${B.replace('http', 'ws')}/ws/rooms/${r.code}`); w.onopen = () => w.send(JSON.stringify({ type: 'hello', token: r.token })); w.onmessage = ({ data }) => { const h = JSON.parse(data).hand; if (h) { ok(h.over ? h.number : h.number - 1); w.close(); } }; }); sum.끝나지않은핸드 += nums.filter((n) => n > lim).length;
  for (let i = 0; i < hands.length; i += 40) await Promise.all(hands.slice(i, i + 40).map(async (h) => { actions[h.hand] = (await srv.actions(r.code, h.hand)).json.actions; })); srv.http.length = 0;
  if (!broken && r.seen[hands[0]?.hand]) { const h = hands[0], k = Object.keys(h.stacks)[0]; h.stacks[k] += 1; broken = true; }
  for (let n = 1; n <= r.last; n++) { sum.핸드++; const h = hands.find((x) => x.hand === n), s = r.seen[n]; if (!h) { sum.목록에없음++; continue; } if (!s) { sum.화면이끝을못본핸드++; continue; } sum.비교한핸드++;
    const ev = s.events.filter((e) => e.type === 'action'), win = {}, ref = {}; for (const e of s.events) if (e.type === 'award') for (const w of e.winners) win[w.seat] = (win[w.seat] ?? 0) + w.amount; else if (e.type === 'refund') ref[e.seat] = (ref[e.seat] ?? 0) + e.amount;
    if (ev.length !== actions[n].length) { sum.행동수가다름++; bad.push([r.code, n, '행동 수', ev.length, actions[n].length]); continue; }
    const a = (l) => JSON.stringify(l.map((e) => [e.seat, e.action, e.amount, e.paid, e.auto ?? null]));
    const diff = [['행동', a(ev), a(actions[n])], ['스택', sorted(s.stacks), sorted(h.stacks)], ['보드', JSON.stringify(s.board), JSON.stringify(h.board)], ['승자', sorted(win), sorted(h.winners)], ['돌려준 칩', sorted(ref), sorted(h.refunds)]].filter(([, x, y]) => x !== y);
    if (diff.length) { sum.내용이다름++; bad.push([r.code, n, ...diff[0]]); } }
  appendFileSync(out, JSON.stringify({ code: r.code, hands: hands.filter((h) => h.hand <= r.last), actions, holes: r.holes, events: Object.fromEntries(Object.entries(r.seen).map(([k, v]) => [k, v.events])), finished: mode === 'full' && r.done, ranks: r.state.ranks, lastStacks: Object.fromEntries(r.state.seats.map((x) => [x.seat, x.stack])), filled: r.filled ?? [] }) + '\n');
}
console.log(JSON.stringify(sum)); console.log(`채운 것과 바로 쓴 것이 섞인 방 ${opened.filter((r) => r.filled?.length && r.filled.length < r.last).length}/${opened.length}`); for (const b of bad.slice(0, 5)) console.log('  다름', JSON.stringify(b).slice(0, 400));
if (!process.env.KEEP) await down('stop'); process.exit(sum.목록에없음 + sum.행동수가다름 + sum.내용이다름 + sum.두번나옴 + sum.끝나지않은핸드 ? 1 : 0);
