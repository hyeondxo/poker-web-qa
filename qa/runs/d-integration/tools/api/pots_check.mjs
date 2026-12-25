// 화면에 보내는 팟 나누기를 룰북 R13만 보고 따로 만든 계산과 비교한다(Issue 48). 분배는 verify_records.py로 따로 본다.
// 사용법: node pots_check.mjs live <서버 주소> <방의 수> <시드> <출력 JSONL>     사람 6명이 자주 올인하는 판을 끝까지
//         node pots_check.mjs scenes <테스트 모드 서버 주소>                     정한 장면. 라운드가 끝난 때의 팟과 실제 분배한 팟을 함께 본다
import { appendFileSync, writeFileSync } from 'node:fs';
import { Seat, Server, sleep, table } from './client.mjs';
import { replay } from './scenario.mjs';
const [mode, base, rooms, seed, out] = process.argv.slice(2);
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const merge = (l) => l.reduce((o, p) => { const q = o.at(-1); if (q && (!p.eligible.length || same(q.eligible, p.eligible))) q.amount += p.amount; else if (p.amount) o.push({ ...p }); return o; }, []);
/** 라운드 도중: 층은 올인한 사람의 금액에서만 생긴다. 남은 금액은 아직 칩이 있는 사람의 팟이다. seats: {paid, folded, allIn} */
export function shown(seats) {
  const live = Object.entries(seats).filter(([, s]) => !s.folded && s.paid > 0), caps = [...new Set(live.filter(([, s]) => s.allIn).map(([, s]) => s.paid))].sort((a, b) => a - b); if (!caps.length) return [];
  let low = 0; const pots = [];
  for (const cap of [...caps, Infinity]) { let amount = 0; for (const s of Object.values(seats)) amount += Math.max(0, Math.min(s.paid, cap) - low); pots.push({ amount, eligible: live.filter(([, s]) => !s.allIn || s.paid >= cap).map(([k]) => +k) }); low = cap; }
  return merge(pots.filter((p) => p.amount));
}
/** 라운드가 끝난 뒤(R13 그대로): 폴드하지 않은 사람이 낸 금액마다 층을 나누고, 폴드한 사람의 칩은 아래층부터 채운다. */
export function closed(seats) {
  const live = Object.entries(seats).filter(([, s]) => !s.folded), caps = [...new Set(live.map(([, s]) => s.paid))].filter(Boolean).sort((a, b) => a - b); let low = 0; const pots = [];
  caps.forEach((cap, i) => { let amount = 0; for (const s of Object.values(seats)) amount += Math.max(0, Math.min(s.paid, i === caps.length - 1 ? Infinity : cap) - low); pots.push({ amount, eligible: live.filter(([, s]) => s.paid >= cap).map(([k]) => +k) }); low = cap; });
  return merge(pots);
}
const n = { states: 0, withPots: 0, most: 0, folded: 0, foldedOver: 0, closed: 0, bad: 0 }, bad = [];
const tally = (st, start, last) => {
  const h = st.hand, seats = {}; for (const q of st.seats) if (start[q.seat]) seats[q.seat] = { paid: start[q.seat] - q.stack, folded: q.folded, allIn: !q.folded && q.stack === 0 };
  const want = shown(seats), key = `${h.number}:${h.turn}`; if (last.key === key) return; last.key = key; n.states++;
  const sum = h.pots.reduce((a, p) => a + p.amount, 0);
  if (!same(want, h.pots.map(({ amount, eligible }) => ({ amount, eligible }))) || (h.pots.length && sum !== h.pot)) { n.bad++; bad.push([st.code, key, want, h.pots, seats]); }
  if (want.length) { n.withPots++; n.most = Math.max(n.most, want.length); const cap = Math.min(...Object.values(seats).filter((s) => s.allIn).map((s) => s.paid)); if (Object.values(seats).some((s) => s.folded && s.paid)) n.folded++; if (Object.values(seats).some((s) => s.folded && s.paid > cap)) n.foldedOver++; }
  // 새 라운드의 첫 차례: 지난 라운드의 금액이 모두 맞춰졌으므로 분배할 때의 규칙과 같아야 한다.
  if (want.length && h.street !== 'preflop' && st.seats.every((q) => !q.bet) && last.street !== `${h.number}${h.street}`) { n.closed++; if (!same(closed(seats), h.pots.map(({ amount, eligible }) => ({ amount, eligible })))) { n.bad++; bad.push(['라운드 끝', st.code, key, closed(seats), h.pots]); } }
  last.street = `${h.number}${h.street}`;
};
if (mode === 'live') {
  let x = Number(seed) >>> 0 || 1; const rnd = () => { x = (x * 1664525 + 1013904223) >>> 0; return x / 2 ** 32; }; writeFileSync(out, '');
  const srv = new Server(base);
  await Promise.all(Array.from({ length: +rooms }, async () => {
    const t = await table(srv, 6, 0, { levelMinutes: 1 }), last = {}, start = {}, holes = {}, events = {}; let over = '';
    const see = (s, i) => { const st = s.state, h = st.hand; if (!h) return; const mine = st.seats[i].cards; if (mine?.length) (holes[h.number] ??= {})[i + 1] = mine; if (h.over) events[h.number] = h.events; if (h.over) return;
      if (i === 0 || !start[h.number]) { start[h.number] ??= Object.fromEntries(st.seats.map((q) => [q.seat, 0])); const paid = {}; for (const e of h.events) if (e.type === 'blind') paid[e.seat] = (paid[e.seat] ?? 0) + e.amount; if (h.turn === last.first || h.number !== last.hand) { last.hand = h.number; last.first = h.turn; for (const q of st.seats) start[h.number][q.seat] = q.stack + q.bet; } }
      if (i === 0) tally(st, start[h.number], last);
      if (h.legal && h.toAct === i + 1 && over !== `${h.number}:${h.turn}`) { over = `${h.number}:${h.turn}`; const L = h.legal, z = L.bet ?? L.raiseTo, k = rnd(); const a = z && k < .12 ? [L.bet ? 'bet' : 'raise', z.max] : z && k < .35 ? [L.bet ? 'bet' : 'raise', Math.min(z.max, Math.round(z.min * (1 + rnd() * 2)))] : L.fold && k < .5 ? ['fold'] : [L.check ? 'check' : 'call']; s.act(...a); } };
    t.seats.forEach((s, i) => { s.onstate = () => see(s, i); see(s, i); }); const end = Date.now() + 80000; while (!t.seats[0].state.finished && Date.now() < end) await sleep(20); await sleep(700);
    const hands = (await srv.hands(t.code)).json.hands, actions = {}; for (const h of hands) actions[h.hand] = (await srv.actions(t.code, h.hand)).json.actions; const f = t.seats[0].state;
    for (const k of Object.keys(events)) for (const e of events[k]) if (e.type === 'reveal') for (const q of e.hands) (holes[k] ??= {})[q.seat] = q.cards;
    appendFileSync(out, JSON.stringify({ code: t.code, humans: 6, bots: 0, total: 18000, hands, actions, holes, boards: {}, events, ranks: f.ranks, finished: f.finished, lastStacks: Object.fromEntries(f.seats.map((q) => [q.seat, q.stack])), problems: [] }) + '\n'); for (const s of t.seats) s.close();
  }));
  console.log(JSON.stringify({ 방: +rooms, 상태: n.states, '팟을 나눠 보인 상태': n.withPots, '가장 많은 팟': n.most, '폴드한 사람의 금액이 있는 상태': n.folded, '폴드한 사람이 올인보다 많이 낸 상태': n.foldedOver, '라운드가 막 끝난 상태': n.closed, 어긋남: n.bad }));
} else {
  const A = (seat, action, amount) => ({ type: 'action', seat, action, ...(amount ? { amount } : {}) }), M = { type: 'mark', name: 'm' }, S = (...x) => x.map((stack, i) => ({ seat: i + 1, stack }));
  const run = async (name, seats, events, want) => {
    const body = { formatVersion: 1, name, seats, button: 1, level: 2, hands: [{ deck: [], events }] }, i = events.indexOf(M), a = await replay(base, body, 'm'), b = i < events.length - 1 ? await replay(base, body) : null; if (a.status !== 200) throw new Error(a.text);
    const s = new Seat(base, a.json.code, a.json.links[1].split('#')[1]); await s.open(); await s.until((q) => q.state?.hand); const got = s.state.hand.pots.map((p) => [p.amount, p.eligible.join('')]); s.close();
    const paid = b?.json.record.hands[0]?.pots.map((p) => [p.amount, p.eligible.join('')]); const ok = same(got, want.shown) && (!want.paid || same(paid, want.paid)); if (!ok) n.bad++;
    console.log(ok ? '[같음]' : '[다름]', name, '/ 화면', JSON.stringify(got), want.paid ? `/ 분배 ${JSON.stringify(paid)}` : '', ok ? '' : `/ 기대 ${JSON.stringify(want)}`);
  };
  const end = (seats, streets) => Array.from({ length: streets }, () => seats.map((s) => A(s, 'check'))).flat();
  // 4명, 버튼 1, SB 2(50), BB 3(100), 첫 차례 4
  await run('올인 하나, 아직 콜 없음', S(3000, 3000, 3000, 1000), [A(4, 'raise', 1000), M], { shown: [[1150, '234']] });
  await run('올인 하나, 두 명 콜, 끝까지 체크', S(3000, 3000, 3000, 1000), [A(4, 'raise', 1000), A(1, 'fold'), A(2, 'call'), A(3, 'call'), M, ...end([2, 3], 3)], { shown: [[3000, '234']], paid: [[3000, '234']] });
  await run('폴드한 사람이 올인보다 적게 냄', S(3000, 3000, 3000, 1000), [A(4, 'call'), A(1, 'raise', 300), A(2, 'call'), A(3, 'call'), A(4, 'raise', 1000), A(1, 'fold'), A(2, 'call'), A(3, 'call'), M, ...end([2, 3], 3)], { shown: [[3300, '234']], paid: [[3300, '234']] });
  await run('폴드한 사람이 올인보다 많이 냄', S(3000, 3000, 3000, 500), [A(4, 'raise', 500), A(1, 'raise', 1000), A(2, 'raise', 1600), A(3, 'call'), A(1, 'fold'), M, ...end([2, 3], 3)], { shown: [[2000, '234'], [2700, '23']], paid: [[2000, '234'], [2700, '23']] });
  await run('올인 둘, 라운드 도중', S(3000, 3000, 1200, 500), [A(4, 'raise', 500), A(1, 'raise', 1000), A(2, 'call'), A(3, 'raise', 1200), M], { shown: [[2000, '1234'], [1700, '123']] });
  await run('올인 둘, 라운드가 끝남', S(3000, 3000, 1200, 500), [A(4, 'raise', 500), A(1, 'raise', 1000), A(2, 'call'), A(3, 'raise', 1200), A(1, 'call'), A(2, 'call'), M, ...end([2, 1], 3)], { shown: [[2000, '1234'], [2100, '123']], paid: [[2000, '1234'], [2100, '123']] });
  await run('올인 뒤 다음 라운드의 베팅', S(3000, 3000, 3000, 500), [A(4, 'raise', 500), A(1, 'call'), A(2, 'call'), A(3, 'call'), A(2, 'bet', 600), M, A(3, 'call'), A(1, 'fold'), ...end([2, 3], 2)], { shown: [[2000, '1234'], [600, '123']], paid: [[2000, '234'], [1200, '23']] });
}
for (const b of bad.slice(0, 4)) console.log('다름', JSON.stringify(b)); process.exit(n.bad ? 1 : 0);
