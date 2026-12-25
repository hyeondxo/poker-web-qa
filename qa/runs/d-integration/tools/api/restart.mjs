// 서버를 끄고 켜면서 같은 상태로 되살아나는지 본다. 인자: <server.sh> <포트> <로그> <Java 인자 파일> <출력 JSONL>
import { execFileSync } from 'node:child_process'; import { appendFileSync, writeFileSync } from 'node:fs';
import { Server, Seat, table, sleep } from './client.mjs';
const [sh, port, log, args, out] = process.argv.slice(2), base = `http://127.0.0.1:${port}`; writeFileSync(out, '');
const ctl = (...a) => execFileSync(sh, a, { stdio: 'inherit' }); const up = () => ctl('start', port, '1500', '0', log, args); let bad = 0;
const say = (ok, name, x = '') => { if (!ok) bad++; console.log(ok ? '[같음]' : '[다름]', name, typeof x === 'string' ? x : JSON.stringify(x)); };
const core = (m) => { const c = structuredClone(m); if (c.level) delete c.level.remainingMs; if (c.hand) delete c.hand.turnRemainingMs; return c; };
const delta = (a, b, p = '') => a && b && typeof a === 'object' && typeof b === 'object' ? [...new Set([...Object.keys(a), ...Object.keys(b)])].flatMap((k) => delta(a[k], b[k], p + '/' + k)) : a === b ? [] : [`${p}: ${JSON.stringify(a)} → ${JSON.stringify(b)}`];
const turn = (t) => { const i = t.seats.findIndex((s, i) => s.state.hand.toAct === i + 1); return [t.seats[i], i + 1]; };
const go = async (t, a, n) => { const [s] = turn(t); const r = await s.tryAct({ type: 'act', hand: s.state.hand.number, turn: s.state.hand.turn, action: a, ...(n ? { amount: n } : {}) }); if (r) throw new Error('거절 ' + r + JSON.stringify(s.state.hand.legal)); const h = s.state.hand; for (const q of t.seats) await q.until((x) => x.state.hand.number === h.number && x.state.hand.turn === h.turn && x.state.hand.over === h.over || x.state.hand.number > h.number); };
const easy = async (t) => { const [s] = turn(t); await go(t, s.state.hand.legal.check ? 'check' : 'call'); };
const toFlop = async (t) => { while (turn(t)[0].state.hand.street === 'preflop') await easy(t); };
const holes = {}; const keep = (t) => t.seats.forEach((s, i) => { const f = (m) => { const c = m.seats[i].cards; if (c && m.hand) ((holes[t.code] ??= {})[m.hand.number] ??= {})[i + 1] = c; }; s.onstate = f; f(s.state); });
const scenes = {
  '프리플랍': async (t) => { await go(t, 'raise', 150); }, '플랍': async (t) => { await toFlop(t); await go(t, 'bet', 120); },
  '올인 직후(콜하기 전)': async (t) => { await toFlop(t); const [s] = turn(t); await go(t, 'bet', s.state.hand.legal.bet.max); },
  '한 명 폴드, 턴': async (t) => { await go(t, 'fold'); while (turn(t)[0].state.hand.street !== 'turn') await easy(t); },
  '핸드가 막 끝남(모두 폴드)': async (t) => { await go(t, 'fold'); await go(t, 'fold'); }, '핸드가 막 끝남(올인 쇼다운)': async (t) => { await go(t, 'raise', 1500); await go(t, 'raise', 3000); await go(t, 'fold'); await go(t, 'call'); },
};
up(); const srv = new Server(base); const tables = [];
const lobby = (await srv.create('로비')).json; await srv.join(lobby.code, '손님'); const lobbyBefore = (await srv.room(lobby.code)).text;
for (const how of ['kill', 'stop']) {
  for (const [name, f] of Object.entries(scenes)) { const t = await table(srv, 3); keep(t); tables.push({ t, how, name, f }); }
  const mine = tables.filter((x) => x.how === how); await Promise.all(mine.map(async (x) => { await x.f(x.t); })); for (const x of mine) x.before = x.t.seats.map((s) => core(s.state)); const lv = mine.map((x) => x.t.seats[0].state.level.remainingMs);
  ctl(how, port); await sleep(how === 'stop' ? 2500 : 500); up();
  for (const [k, x] of mine.entries()) {
    const label = `${how === 'kill' ? '강제로 끔' : '정상으로 끔'} / ${x.name}`; let d = [];
    for (const [i, old] of x.t.seats.entries()) { const s = new Seat(base, x.t.code, old.token); await s.open(); await s.until((q) => q.state, 10000, label); x.t.seats[i] = s; }
    await sleep(150); for (const [i, s] of x.t.seats.entries()) d.push(...delta(x.before[i], core(s.state)).map((q) => `${i + 1}번 ${q}`)); // 모두 돌아온 뒤에 비교한다(멈춤과 끊김 표시가 풀림). 30초는 새로 센다(ON11).
    // 비교가 틀린 값을 잡는지: 켠 뒤의 상태에서 한 곳만 바꾼 사본을 같은 비교에 넣는다.
    if (k === 0) { const c = core(x.t.seats[0].state), me = c.seats.find((q) => q.cards?.length); const plant = { '칩 1': (m) => { m.seats[1].stack += 1; }, '손패': (m) => { m.seats[c.seats.indexOf(me)].cards.reverse(); }, '차례': (m) => { m.hand.toAct = m.hand.toAct % 3 + 1; }, '핸드 번호': (m) => { m.hand.number++; }, '추가 시간': (m) => { m.seats[0].extraMs -= 1; } };
      const got = Object.entries(plant).map(([n, f]) => { const m = structuredClone(c); f(m); return [n, delta(c, m).length]; }); say(got.every((g) => g[1] > 0), `비교의 확인 (${how}): 한 곳만 바꾼 사본을 잡음`, got.map((g) => g.join(' ')).join(', ')); }
    const after = x.t.seats[0].state.level.remainingMs; keep(x.t); const over = x.before[0].hand.over;
    if (over && d.length) { const moved = x.t.seats[0].state.hand.number === x.before[0].hand.number + 1; const b = x.before[0], a = x.t.seats[0].state; const chips = b.seats.every((q, i) => q.stack === a.seats[i].stack + a.seats[i].bet); say(moved && chips, label, `이미 다음 핸드로 넘어감, 스택 이어짐 ${chips}`); } else say(!d.length, label, d.slice(0, 4).join(' ; ') || `자리 3개의 상태가 모두 같음, 레벨 남은 시간 ${lv[k]} → ${after}`);
    if (Math.abs(after - lv[k]) > 3000) say(false, label + ' 레벨 시간', `${lv[k]} → ${after}`);
  }
  say((await srv.room(lobby.code)).text === lobbyBefore, `대기실 (${how})`);
  // 되살린 뒤 두 핸드를 더 진행해 이어지는지 본다.
  await Promise.all(mine.map(async (x) => { const n = x.before[0].hand.number + 2; const end = Date.now() + 30000; while (Date.now() < end && !x.t.seats[0].state.finished && x.t.seats[0].state.hand.number < n) { if (x.t.seats[0].state.hand.over || x.t.seats[0].state.hand.toAct === null) { await sleep(50); continue; } const [s] = turn(x.t); if (!s?.state.hand.legal) { await sleep(20); continue; } await easy(x.t); } say(x.t.seats[0].state.finished || x.t.seats[0].state.hand.number >= n, `이어서 진행 / ${x.name} (${how})`, `핸드 ${x.t.seats[0].state.hand.number}`); }));
}
await sleep(800);
for (const { t } of tables) { const all = (await srv.hands(t.code)).json.hands; const actions = {}; for (const h of all) actions[h.hand] = (await srv.actions(t.code, h.hand)).json.actions; appendFileSync(out, JSON.stringify({ code: t.code, hands: all, actions, holes: holes[t.code], events: {} }) + '\n'); for (const s of t.seats) s.close(); }
console.log('다른 것', bad); ctl('stop', port); process.exit(0);
