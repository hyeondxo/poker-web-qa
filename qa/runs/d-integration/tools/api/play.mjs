// 사람 자리를 무작위로 두어 토너먼트를 끝까지 진행하고, 자리마다 받은 것을 검사해 기록을 남긴다.
// 인자: <서버 주소> <방의 수> <사람 수> <봇 수> <방식: random|shove> <시드> <출력 JSONL>
import { appendFileSync, writeFileSync } from 'node:fs';
import { Server, table, sleep } from './client.mjs';
const [base, rooms, humans, bots, style, seed, out] = process.argv.slice(2); let x = Number(seed) >>> 0 || 1;
const rnd = () => { x = (x * 1664525 + 1013904223) >>> 0; return x / 2 ** 32; }; const int = (a, b) => a + Math.floor(rnd() * (b - a + 1));
const CARD = /"([2-9TJQKA][cdhs])"/g; writeFileSync(out, '');
export function choose(L) {
  if (style === 'shove') { const z = L.bet ?? L.raiseTo; return z ? [L.bet ? 'bet' : 'raise', z.max] : [L.callTo !== null ? 'call' : 'check']; }
  const z = L.bet ?? L.raiseTo, k = rnd();
  if (z && k < .28) return [L.bet ? 'bet' : 'raise', k < .06 ? z.max : k < .16 ? z.min : int(z.min, Math.min(z.max, z.min * 3))];
  if (L.fold && k < .45) return ['fold']; return [L.check ? 'check' : 'call'];
}
const sum = { rooms: 0, hands: 0, messages: 0, leaks: 0, chipErrors: 0, rejected: 0, stuck: 0, control: 0 };
async function one() {
  const srv = new Server(base), t = await table(srv, +humans, +bots, { levelMinutes: 1 }); const total = 3000 * (+humans + +bots);
  const holes = {}, boards = {}, events = {}, problems = []; let last = Date.now();
  const look = (s, i) => { const me = i + 1;
    const m = s.state, raw = s.raw.at(-1); last = Date.now(); if (!m.hand) return; const h = m.hand; sum.messages++;
    const chips = m.seats.reduce((a, q) => a + q.stack, 0) + h.pot; if (chips !== total) { sum.chipErrors++; problems.push(`칩 합 ${chips} hand ${h.number} turn ${h.turn}`); }
    const mine = m.seats.find((q) => q.seat === me).cards ?? []; if (mine.length) (holes[h.number] ??= {})[me] = mine;
    boards[h.number] = h.board; if (h.over) events[h.number] = h.events;
    const open = h.events.flatMap((e) => e.type === 'reveal' ? e.hands.flatMap((q) => q.cards) : e.type === 'show' ? e.cards : []);
    for (const e of h.events) { if (e.type === 'reveal') for (const q of e.hands) (holes[h.number] ??= {})[q.seat] = q.cards; if (e.type === 'show') (holes[h.number] ??= {})[e.seat] = e.cards; }
    const seen = [...raw.matchAll(CARD)].map((c) => c[1]); const extra = seen.filter((c) => !mine.includes(c) && !h.board.includes(c) && !open.includes(c));
    if (extra.length) { sum.leaks++; problems.push(`노출 seat ${me} hand ${h.number} ${extra}`); }
    // 찾는 방법의 확인: 자기 패를 허용 목록에서 빼면 걸려야 한다.
    if (mine.length && !open.includes(mine[0]) && seen.some((c) => mine.includes(c))) sum.control++;
    if (t.seats.some((o) => raw.includes(o.token))) { sum.leaks++; problems.push('토큰 노출'); }
  };
  const done = new Set();
  const drive = (s, i) => { look(s, i); const h = s.state.hand; if (h?.legal && h.toAct === i + 1) { const k = h.number + ':' + h.turn; if (done.has(k)) return; done.add(k); const [a, n] = choose(h.legal); s.act(a, n); } };
  t.seats.forEach((s, i) => { s.onstate = () => drive(s, i); drive(s, i); });
  while (!t.seats[0].state.finished) { await sleep(20); if (Date.now() - last > 15000) { sum.stuck++; problems.push('멈춤 ' + JSON.stringify(t.seats[0].state.hand).slice(0, 400)); break; } }
  await sleep(700);
  for (const [i, s] of t.seats.entries()) { if (s.rejected.length) { sum.rejected += s.rejected.length; problems.push(`거절 seat ${i + 1} ${JSON.stringify(s.rejected[0])}`); } }
  // 저장소가 멈춘 동안이면 500(RESULT_UNKNOWN)이라 돌아올 때까지 다시 묻는다.
  const ask = async (f) => { for (let k = 0; ; k++) { const r = await f().catch(() => null); if (r?.status === 200 || k > 60) return r; sum.asked = (sum.asked ?? 0) + 1; await sleep(500); } };
  const hands = (await ask(() => srv.hands(t.code))).json.hands; const actions = {}; for (const h of hands) actions[h.hand] = (await ask(() => srv.actions(t.code, h.hand))).json.actions;
  const final = t.seats[0].state; for (const s of t.seats) s.close();
  // 기록 조회 응답에는 손패와 토큰이 없어야 한다.
  const http = srv.http.filter((r) => r.method === 'GET').map((r) => r.text).join(''); if (t.seats.some((s) => http.includes(s.token)) || /"(hole|cards|deck)"/.test(http)) { sum.leaks++; problems.push('HTTP 노출'); }
  sum.rooms++; sum.hands += hands.length;
  appendFileSync(out, JSON.stringify({ code: t.code, humans: +humans, bots: +bots, total, hands, actions, holes, boards, events, ranks: final.ranks, finished: final.finished, lastStacks: Object.fromEntries(final.seats.map((q) => [q.seat, q.stack])), problems }) + '\n');
  if (problems.length) console.log(t.code, problems.slice(0, 5));
}
for (let i = 0; i < +rooms; i += 5) await Promise.all(Array.from({ length: Math.min(5, rooms - i) }, () => one().catch((e) => { sum.stuck++; console.log('오류', e.stack.slice(0, 400)); })));
console.log(JSON.stringify(sum));
