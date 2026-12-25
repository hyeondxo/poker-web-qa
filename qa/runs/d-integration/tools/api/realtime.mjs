// 온라인 룰 가운데 실제 시간과 진짜 WebSocket으로 보는 것. 줄마다 방을 따로 만들어 동시에 돌린다(가장 긴 줄이 약 95초).
// 사용법: node realtime.mjs <일반 실행 서버 주소> <결과.json>
import { writeFileSync } from 'node:fs';
import { Seat, Server, sleep, table } from './client.mjs';
const [base, out] = process.argv.slice(2); const srv = new Server(base), rows = [];
const seat = (t) => t.seats.find((s, i) => s.state.hand.toAct === i + 1); const idx = (t, s) => t.seats.indexOf(s) + 1;
const q = (s, n) => s.state.seats.find((x) => x.seat === n);
async function row(id, text, f) { const got = {}, bad = []; const ok = (name, v, seen) => { got[name] = seen ?? v; if (!v) bad.push(name); }; try { await f(ok); } catch (e) { bad.push('오류 ' + e.message); } rows.push({ id, text, pass: !bad.length, bad, got }); }
const again = async (t, s) => { const n = new Seat(base, t.code, s.token); await n.open(); await n.until((x) => x.state?.hand, 5000, '재접속'); return n; };
await Promise.all([
  row('ON07 실제 시간', '차례에 연결을 닫고 28.5초에 돌아오면 남은 시간이 1.5초쯤이고 콜이 처리된다', async (ok) => {
    const t = await table(srv, 3), s = seat(t), me = idx(t, s), o = t.seats[me % 3], t0 = Date.now() - (30000 - s.state.hand.turnRemainingMs); s.close();
    await sleep(16500); ok('16.5초에 끊김 표시', q(o, me).connected === false); ok('차례는 그대로', o.state.hand.toAct === me);
    await sleep(28500 - (Date.now() - t0)); const n = await again(t, s); const r = n.state.hand.turnRemainingMs; ok('남은 시간', r > 800 && r <= 1600, r);
    ok('추가 시간 그대로', q(n, me).extraMs === 60000, q(n, me).extraMs); ok('자기 손패', q(n, me).cards?.length === 2); ok('콜 처리', await n.tryAct({ type: 'act', hand: n.state.hand.number, turn: n.state.hand.turn, action: 'call' }) === null); ok('접속 표시', q(n, me).connected === true);
  }),
  row('ON01·ON07 실제 시간', '추가 시간까지 써서 88.5초에 돌아와도 콜이 처리된다', async (ok) => {
    const t = await table(srv, 3), s = seat(t), me = idx(t, s), t0 = Date.now() - (30000 - s.state.hand.turnRemainingMs); s.close();
    await sleep(88500 - (Date.now() - t0)); const n = await again(t, s); const r = q(n, me).extraMs; ok('30초는 0', n.state.hand.turnRemainingMs === 0, n.state.hand.turnRemainingMs); ok('추가 시간', r > 700 && r <= 1600, r);
    ok('콜 처리', await n.tryAct({ type: 'act', hand: n.state.hand.number, turn: n.state.hand.turn, action: 'call' }) === null); ok('폴드 아님', !q(n, me).folded);
  }),
  row('ON01·ON02·ON09 실제 시간', '90초에 폴드되고 바로 뒤에 도착한 콜은 TOO_LATE', async (ok) => {
    const t = await table(srv, 3), s = seat(t), me = idx(t, s), h = s.state.hand, t0 = s.at - (30000 - h.turnRemainingMs), before = q(s, me).stack;
    await s.until((x) => x.state.hand.turn !== h.turn, 95000, '시간 초과'); const ms = Date.now() - t0; ok('끝난 시각', ms > 89700 && ms < 91000, ms); s.send({ type: 'act', hand: h.number, turn: h.turn, action: 'call' }); await s.until((x) => x.rejected.length, 3000);
    ok('거절', s.rejected[0].reason === 'TOO_LATE', s.rejected[0].reason); ok('폴드', q(s, me).folded); ok('칩 그대로', q(s, me).stack === before); ok('기록에 timeout', s.state.hand.events.some((e) => e.type === 'action' && e.seat === me && e.auto === 'timeout'));
  }),
  row('ON06 실제 시간', '올인한 뒤 연결을 닫고 16초 뒤 상대가 콜하면 결과대로 받는다', async (ok) => {
    const t = await table(srv, 2), s = seat(t), me = idx(t, s), o = t.seats[me % 2], z = s.state.hand.legal.raiseTo; await s.tryAct({ type: 'act', hand: 1, turn: s.state.hand.turn, action: 'raise', amount: z.max }); s.close();
    await sleep(16500); ok('끊김 표시', q(o, me).connected === false); ok('기다리는 중', !o.state.hand.over && o.state.hand.toAct !== me); o.act('call'); await o.until((x) => x.state.hand.over, 5000, '끝');
    const w = Object.assign({}, ...o.state.hand.events.filter((e) => e.type === 'award').flatMap((e) => e.winners.map((y) => ({ [y.seat]: y.amount })))); ok('받은 칩 합', Object.values(w).reduce((a, b) => a + b, 0) === 6000, w); ok('스택이 결과와 같음', [1, 2].every((n) => q(o, n).stack === (w[n] ?? 0)));
  }),
  row('ON05·ON11 실제 시간', '한 사람과 봇 3개: 연결을 닫으면 15초 뒤 멈추고, 25초 뒤 돌아왔을 때 핸드, 차례, 레벨 시간이 멈춘 때 그대로', async (ok) => {
    const t = await table(srv, 1, 3), s = t.seats[0]; await s.until((x) => x.state.hand.toAct === 1 || x.state.hand.over, 20000, '내 차례'); const h = s.state.hand, lv = s.state.level.remainingMs, at = Date.now(); s.close(); await sleep(40000);
    const n = await again(t, s), gone = lv - n.state.level.remainingMs; ok('핸드와 차례가 그대로', n.state.hand.number === h.number && n.state.hand.turn === h.turn, [h.number, h.turn, n.state.hand.number, n.state.hand.turn]);
    ok('레벨 시간은 마지막 신호(닫기 전 0~5초)부터 15초까지만 흐름', gone > 9500 && gone < 16500, gone); ok('30초를 새로 셈', n.state.hand.toAct !== 1 || n.state.hand.turnRemainingMs > 29000, n.state.hand.turnRemainingMs); ok('멈춤이 풀림', n.state.paused === false);
  }),
  row('ON10·ON11 봇 차례', '한 사람과 봇 3개: 봇의 차례에 나가면 12초 동안 봇이 행동하지 않는다', async (ok) => {
    const t = await table(srv, 1, 3), s = t.seats[0]; for (;;) { await s.until((x) => x.state.hand && !x.state.hand.over && (x.state.hand.toAct !== null), 30000, '차례'); if (s.state.hand.toAct !== 1) break; const k = s.state.hand.turn; s.act(s.state.hand.legal.check ? 'check' : 'call'); await s.until((x) => x.state.hand.turn !== k || x.state.hand.over); }
    const h = s.state.hand, t0 = Date.now(), lv0 = s.state.level.remainingMs; s.send({ type: 'leave' }); await sleep(12000);
    const n = await again(t, s); ok('차례 그대로', n.state.hand.number === h.number && n.state.hand.turn === h.turn, [h.turn, n.state.hand.turn]); ok('레벨 시간 그대로', lv0 - n.state.level.remainingMs < 1500, lv0 - n.state.level.remainingMs);
    await n.until((x) => x.state.hand.turn !== h.turn || x.state.hand.over, 4000, '봇이 이어서 행동'); ok('봇이 이어서 행동', true);
  }),
  row('ON11 핸드 사이', '핸드가 끝나고 다음 핸드 전에 나가면 12초 동안 다음 핸드가 시작되지 않는다', async (ok) => {
    const t = await table(srv, 1, 3), s = t.seats[0]; s.onstate = (m) => { const h = m.hand; if (h?.legal && h.toAct === 1) s.act(h.legal.check ? 'check' : 'fold'); }; s.onstate(s.state); await s.until((x) => x.state.hand.over, 60000, '핸드 끝'); s.onstate = null; const k = s.state.hand.number; s.send({ type: 'leave' }); await sleep(20000);
    const n = await again(t, s); ok('돌아온 때의 핸드 번호가 그대로', n.state.hand.number === k, [k, n.state.hand.number]); ok('돌아온 뒤 다음 핸드', await n.until((x) => x.state.hand.number === k + 1 && !x.state.paused, 12000, '다음 핸드').then(() => true));
  }),
  row('ON08 두 탭', '앞 탭의 행동, 나가기, 돌아오기, 옛 번호로 다시 접속은 모두 새 탭에 영향이 없다', async (ok) => {
    const t = await table(srv, 3), a = seat(t), me = idx(t, a), o = t.seats[me % 3], turn = a.state.hand.turn, b = await again(t, a); await a.until((x) => x.replaced, 3000, 'replaced');
    a.send({ type: 'act', hand: 1, turn, action: 'call' }); await a.until((x) => x.rejected.length, 3000, '거절'); ok('앞 탭의 콜', a.rejected[0].reason === 'REPLACED_TAB', a.rejected[0].reason); a.send({ type: 'leave' }); a.send({ type: 'return' }); await sleep(500);
    ok('앞 탭의 나가기는 무시', q(o, me).away === false && q(o, me).connected === true && o.state.hand.toAct === me, [q(o, me).away, q(o, me).connected, o.state.hand.toAct]);
    const c = new Seat(base, t.code, a.token); await c.open(false); c.send({ type: 'hello', token: a.token, order: a.order }); await sleep(500); ok('옛 번호로는 못 가져감', !b.replaced && c.replaced === true, [!!b.replaced, !!c.replaced]);
    a.close(); c.close(); await sleep(16500); ok('앞 탭을 닫아도 접속으로 보임', q(o, me).connected === true); ok('새 탭의 콜', await b.tryAct({ type: 'act', hand: 1, turn, action: 'call' }) === null);
  }),
  row('ON09 동시에', '같은 콜을 한 연결에서 20번 연달아 보내도 한 번만 처리된다', async (ok) => {
    const t = await table(srv, 3), s = seat(t), me = idx(t, s), m = { type: 'act', hand: 1, turn: s.state.hand.turn, action: 'call' }; for (let i = 0; i < 20; i++) s.send(m); await s.until((x) => x.rejected.length === 19, 5000, '거절 19개'); ok('거절 19개', s.rejected.every((r) => r.reason === 'TOO_LATE'), [...new Set(s.rejected.map((r) => r.reason))]);
    ok('칩은 한 번만', q(s, me).stack === 2950, q(s, me).stack); ok('행동 하나', s.state.hand.events.filter((e) => e.type === 'action').length === 1);
  }),
  row('SEC 남의 자리', '남의 자리 번호를 적은 행동은 거절되고 상태가 그대로', async (ok) => {
    const t = await table(srv, 3), s = seat(t), me = idx(t, s), o = t.seats[me % 3], turn = s.state.hand.turn; o.send({ type: 'act', seat: me, hand: 1, turn, action: 'fold' }); await o.until((x) => x.rejected.length, 3000); ok('남의 이름', o.rejected[0].reason === 'INVALID_TOKEN', o.rejected[0].reason);
    s.send({ type: 'act', seat: (me % 3) + 1, hand: 1, turn, action: 'fold' }); await s.until((x) => x.rejected.length, 3000); ok('내 차례에 남의 번호', s.rejected[0].reason === 'INVALID_TOKEN', s.rejected[0].reason); ok('그대로', s.state.hand.turn === turn && !s.state.seats.some((x) => x.folded));
  }),
  row('ON08·ON11 옛 연결의 돌아오기', '나간 연결이 return을 보내도 접속한 사람이 없으면 멈춰 있다', async (ok) => {
    const t = await table(srv, 1, 3), s = t.seats[0]; await s.until((x) => x.state.hand.toAct === 1, 20000, '내 차례'); const h = s.state.hand, lv = s.state.level.remainingMs, n0 = s.raw.length; s.send({ type: 'leave' }); await sleep(500); s.send({ type: 'return' }); await sleep(20000); s.close();
    ok('나간 연결이 받은 것', true, s.raw.slice(n0).map((r) => JSON.parse(r)).map((m) => m.type === 'state' ? ['state', m.paused, m.hand.turn, q({ state: m }, 1).away, q({ state: m }, 1).connected] : m.type).slice(0, 8)); const n = await again(t, s); ok('차례 그대로', n.state.hand.turn === h.turn, [h.turn, n.state.hand.turn]); ok('레벨 시간 그대로', lv - n.state.level.remainingMs < 1500, lv - n.state.level.remainingMs);
  }),
  row('ON05 신호', '연결은 열어 두고 신호만 끊으면 15~20초에 끊김, 신호를 다시 보내면 접속', async (ok) => {
    const t = await table(srv, 3), s = seat(t), me = idx(t, s), o = t.seats[me % 3]; await s.until((x) => x.pings, 7000, 'ping'); const t0 = Date.now(); s.mute = true; await o.until(() => q(o, me).connected === false, 25000, '끊김'); const ms = Date.now() - t0; ok('끊김까지', ms > 14000 && ms < 21000, ms); s.mute = false; await o.until(() => q(o, me).connected === true, 7000, '다시 접속'); ok('다시 접속 표시', true); ok('ping 간격', true, s.pings);
  }),
]);
for (const r of rows) console.log(r.pass ? '통과' : '실패', r.id, r.bad.join(', '), JSON.stringify(r.got)); writeFileSync(out, JSON.stringify(rows, null, 1)); process.exit(0);
