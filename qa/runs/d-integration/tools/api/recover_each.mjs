// Cassandra가 다시 답한 때부터 방 만들기, 방 조회, 진행 중인 판, 열려 있던 WebSocket이 돌아온 시간을 따로 잰다.
// 멈춘 동안 보낸 행동이 두 번 처리되지 않는지도 본다. 인자: <서버 주소> <compose.yaml> <pause|stop> <멈춰 둘 초>
import { execFileSync } from 'node:child_process';
import { Server, Seat, table, sleep } from './client.mjs';

const [base, compose, how, secs] = process.argv.slice(2);
const srv = new Server(base);
const dc = (...a) => execFileSync('docker', ['compose', '-f', compose, ...a], { stdio: 'ignore' });
const plan = [['raise', 200], ['call'], ['fold'], ['raise', 3000]];
const tables = [];
for (const [action, amount] of plan) {
  const t = await table(srv, 3);
  const i = t.seats.findIndex((s, k) => s.state.hand.toAct === k + 1);
  const h = t.seats[i].state.hand;
  tables.push({ t, i, action, message: { type: 'act', hand: h.number, turn: h.turn, action, ...(amount ? { amount } : {}) } });
}
const idle = await table(srv, 3); // 멈춘 동안 아무것도 하지 않는 방

dc(how, 'cassandra');
const down = Date.now();
for (const x of tables) x.t.seats[x.i].send(x.message);
// 처음 결함을 찾은 방법처럼 멈춘 동안 방 만들기를 여섯 번 보내고, 같은 행동도 한 번 더 보낸다.
const during = Array.from({ length: 6 }, () => srv.create('a').then((r) => `${r.status} ${r.text.slice(0, 60)}`, (e) => e.name));
await sleep(secs * 500);
for (const x of tables) x.t.seats[x.i].send(x.message);
await sleep(Math.max(0, down + secs * 1000 - Date.now()));
console.log('멈춘 동안 방 만들기 →', [...new Set(await Promise.all(during))].join(' | '));
console.log('멈춘 동안 온 거절', tables.flatMap((x) => x.t.seats[x.i].rejected).length, '끊긴 연결', tables.flatMap((x) => x.t.seats).filter((s) => s.closed).length);

if (how === 'pause') dc('unpause', 'cassandra');
else dc('start', 'cassandra');
let t0;
for (;;) {
  t0 = Date.now(); // 답을 받은 조회를 보낸 때. 실제로 답할 수 있게 된 때보다 늦지 않다.
  try { dc('exec', '-T', 'cassandra', 'cqlsh', '-e', 'select release_version from system.local'); break; } catch { await sleep(200); }
}
const mark = tables.map((x) => x.t.seats.map((s) => s.raw.length));
console.log(`${how} ${((t0 - down) / 1000).toFixed(1)}초 뒤 Cassandra가 답함`);

/** 0.3초마다 새로 시도해 처음 성공이 끝난 때까지의 시간. 앞의 시도가 느려도 기다리지 않는다. */
async function first(tryOnce, limit = 90) {
  let done = null; const fails = [];
  while (done === null && Date.now() - t0 < limit * 1000) {
    tryOnce().then((ok) => { if (ok === true) done ??= Date.now() - t0; else fails.push(ok); }, (e) => fails.push(e.name));
    await sleep(300);
  }
  return { sec: done === null ? null : done / 1000, fails };
}
const text = (r) => (r.sec === null ? '90초 안에 안 됨' : r.sec.toFixed(1) + '초') + (r.fails.length ? ` (그 전의 실패 ${r.fails.length})` : '');
const worst = (rs) => rs.reduce((a, b) => (a.sec === null || (b.sec !== null && a.sec >= b.sec) ? a : b));

const state = async (code, token) => { const s = new Seat(base, code, token); try { await s.open(); await s.until((q) => q.state, 3000); return s.state; } finally { s.close(); } };
const get = (code) => first(async () => { const r = await srv.room(code); return r.status === 200 || r.status; });
// 열려 있던 연결: 상태가 저절로 다시 온 때
const sockets = Promise.all(tables.map((x, k) => first(async () => x.t.seats.every((s, j) => s.raw.slice(mark[k][j]).some((m) => m.includes('"state"'))) || (x.t.seats.some((s) => s.closed) ? '끊김' : '아직'))));
// 새 접속은 같은 자리의 원래 연결을 밀어낸다(ON08). 그래서 원래 연결을 다 본 뒤에 열고, 그 뒤로는 새 연결을 쓴다.
const [create, gets, idleGet, open, fresh] = await Promise.all([
  first(async () => { const r = await srv.create('b'); return r.status === 200 || r.status; }),
  Promise.all(tables.map((x) => get(x.t.code))),
  get(idle.code),
  sockets,
  sockets.then(() => Promise.all(tables.map((x) => first(async () => !!(await state(x.t.code, x.t.seats[0].token)) || '없음')))),
]);
await sleep(500);
console.log('새 접속 뒤 자리 1의 원래 연결이 받은 replaced', tables.filter((x) => x.t.seats[0].raw.some((m) => m.includes('"replaced"'))).length, '/ 4');
for (const x of tables) { const s = new Seat(base, x.t.code, x.t.seats[0].token); await s.open(); await s.until((q) => q.state, 5000); s.rejected.unshift(...x.t.seats[0].rejected); x.t.seats[0] = s; }
// 진행 중인 판: 열려 있던 연결로 다음 행동이 처리되는 때
const next = await Promise.all([...tables.map((x) => x.t), idle].map(async (t) => {
  const s0 = t.seats[0]; let sent = '';
  const start = s0.state.hand.turn + ':' + s0.state.hand.number;
  return first(async () => {
    const h = s0.state.hand;
    if (h.turn + ':' + h.number !== start) return true;
    const s = t.seats[h.toAct - 1]; const key = h.number + ':' + h.turn;
    if (s?.state.hand.legal && sent !== key) { sent = key; s.act(s.state.hand.legal.check ? 'check' : 'call'); }
    return '아직';
  });
}));
console.log('방 만들기:', text(create));
console.log('방 조회: 행동한 판 4개 중 가장 늦은 것', text(worst(gets)), '/ 쉬던 판', text(idleGet));
console.log('열려 있던 WebSocket에 상태가 다시 옴(4개 중 가장 늦은 것):', text(worst(open)));
console.log('새 WebSocket 접속(4개 중 가장 늦은 것):', text(worst(fresh)));
console.log('진행 중인 판의 다음 행동이 처리됨(쉬던 판까지 5개 중 가장 늦은 것):', text(worst(next)));

let bad = 0;
for (const x of tables) {
  const s = x.t.seats[x.i], seat = x.i + 1;
  const acts = (await srv.actions(x.t.code, 1)).json?.actions;
  const h = s.state.hand;
  const events = h.number === 1 ? h.events.filter((e) => e.type === 'action' && e.seat === seat) : acts.filter((a) => a.seat === seat);
  const same = events.filter((e) => e.action === x.action).length;
  const chips = s.state.seats.reduce((a, q) => a + q.stack, 0) + h.pot;
  const ok = events.length <= 1 && chips === 9000;
  if (!ok) bad++;
  console.log(ok ? '[같음]' : '[다름]', `멈춘 동안 보낸 ${x.action}: 그 자리의 행동 ${events.length}번(${events.map((e) => e.action).join()}), 보낸 행동 ${same}번, 칩 합 ${chips}, 거절 ${s.rejected.map((r) => r.reason).join() || '없음'}`);
}
const all = [create, ...gets, idleGet, ...open, ...fresh, ...next];
console.log('10초를 넘은 것', all.filter((r) => r.sec === null || r.sec > 10).length, '/ 두 번 처리되거나 칩이 틀린 것', bad);
process.exit(0);
