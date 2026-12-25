// Cassandra를 멈춘 채 행동하고, 다시 켠 뒤 한 번만 처리됐는지 본다.
// 인자: <서버 주소> <compose.yaml> <pause|stop> <멈춰 둘 초> <출력 JSONL>. 이 compose의 cassandra 서비스만 멈춘다.
import { execFileSync } from 'node:child_process'; import { writeFileSync, appendFileSync } from 'node:fs';
import { Server, Seat, table, sleep } from './client.mjs';
const [base, compose, how, secs, out] = process.argv.slice(2); const srv = new Server(base); writeFileSync(out, '');
const dc = (...a) => execFileSync('docker', ['compose', '-f', compose, ...a], { stdio: 'ignore' });
const off = () => dc(how, 'cassandra'), on = () => how === 'pause' ? dc('unpause', 'cassandra') : dc('up', '-d', '--wait', 'cassandra');
const ts = []; const plan = [['raise', 200], ['call'], ['fold'], ['raise', 3000]];
for (const [a, n] of plan) { const t = await table(srv, 3); const i = t.seats.findIndex((s, k) => s.state.hand.toAct === k + 1); ts.push({ t, i, a, n, h: t.seats[i].state.hand, before: t.seats[i].state.seats[i].stack, holes: {} }); t.seats.forEach((s, k) => { const f = (m) => { const c = m.seats[k].cards; if (c && m.hand) (ts.find((x) => x.t === t).holes[m.hand.number] ??= {})[k + 1] = c; }; s.onstate = f; f(s.state); }); }
const t0 = Date.now(); const at = () => ((Date.now() - t0) / 1000).toFixed(1) + '초'; off(); console.log(how, at());
for (const x of ts) { x.m = { type: 'act', hand: x.h.number, turn: x.h.turn, action: x.a, ...(x.n ? { amount: x.n } : {}) }; x.n0 = x.t.seats[x.i].raw.length; x.t.seats[x.i].send(x.m); }
const http = srv.create('멈춤').then((r) => `${r.status} ${r.text.slice(0, 80)}`, (e) => e.message).then((r) => console.log('멈춘 동안 방 만들기 →', r, at()));
const get = srv.room(ts[0].t.code).then((r) => `${r.status} ${r.text.slice(0, 60)}`, (e) => e.message).then((r) => console.log('멈춘 동안 방 조회 →', r, at()));
await sleep(secs * 500); for (const x of ts) x.t.seats[x.i].closed || x.t.seats[x.i].send(x.m); // 답이 없어 같은 행동을 한 번 더 보낸 사람
await sleep(secs * 500); for (const x of ts) { const s = x.t.seats[x.i]; console.log(`멈춘 동안 ${x.a} 받은 것:`, s.raw.slice(x.n0).map((r) => { const m = JSON.parse(r); return m.type === 'state' ? `state(turn ${m.hand.turn})` : r; }).join(' | ') || '없음', '연결', s.closed ?? '유지'); }
on(); console.log('다시 켬', at()); await Promise.all([http, get]);
let bad = 0;
for (const x of ts) {
  let s = x.t.seats[x.i]; const end = Date.now() + 60000;
  // 연결이 살아 있으면 저절로 상태가 다시 오는지 보고, 끊겼으면 다시 접속한다.
  if (s.closed) { s = new Seat(base, x.t.code, s.token); await s.open(); x.t.seats[x.i] = s; } const n = s.raw.length; const wait = Date.now(); await s.until((q) => q.raw.length > n, 12000).catch(() => {});
  const auto = s.raw.length > n; const f = new Seat(base, x.t.code, s.token); while (Date.now() < end) { await f.open().catch(() => {}); if (await f.until((q) => q.state, 5000).catch(() => null)) break; }
  if (!f.state) { bad++; console.log('[다름]', x.a, '되살아나지 않음'); continue; }
  const same = f.state.hand.number === x.h.number, applied = !same || f.state.hand.turn > x.h.turn; let again = '이미 처리됨'; if (!applied) { again = '처리 안 됨, 다시 보냄 → ' + (await f.tryAct(x.m) ?? '받아들임'); } else if (same) again += ', 다시 보냄 → ' + (await f.tryAct(x.m)); await sleep(200);
  const mine = f.state.seats[x.i], count = f.state.hand.number === x.h.number ? f.state.hand.events.filter((e) => e.type === 'action' && e.seat === x.i + 1).length : 1; const sum = f.state.seats.reduce((a, q) => a + q.stack, 0) + f.state.hand.pot; const ok = count === 1 && sum === 9000; if (!ok) bad++;
  console.log(ok ? '[같음]' : '[다름]', x.a, `저절로 다시 옴 ${auto}`, again, `그 자리의 행동 ${count}번, 스택 ${x.before} → ${mine.stack}, 칩 합 ${sum}`, '거절', JSON.stringify(s.rejected)); f.close();
  // 세 자리로 핸드를 끝낸다.
  const seats = []; for (const [k, o] of x.t.seats.entries()) { o.close(); const q = new Seat(base, x.t.code, o.token); await q.open(); await q.until((z) => z.state); const g = (m) => { const c = m.seats[k].cards; if (c && m.hand) (x.holes[m.hand.number] ??= {})[k + 1] = c; }; q.onstate = g; g(q.state); seats.push(q); }
  const stop = Date.now() + 15000; while (Date.now() < stop && !seats[0].state.finished && seats[0].state.hand.number < 3) { const k = seats[0].state.hand.toAct; const q = k && seats[k - 1]; if (q?.state.hand.legal) await q.tryAct({ type: 'act', hand: q.state.hand.number, turn: q.state.hand.turn, action: q.state.hand.legal.check ? 'check' : 'call' }); else await sleep(20); }
  await sleep(300); const hands = (await srv.hands(x.t.code)).json.hands; const actions = {}; for (const h of hands) actions[h.hand] = (await srv.actions(x.t.code, h.hand)).json.actions; appendFileSync(out, JSON.stringify({ code: x.t.code, hands, actions, holes: x.holes, events: {} }) + '\n'); for (const q of seats) q.close();
}
console.log('다른 것', bad); process.exit(0);
