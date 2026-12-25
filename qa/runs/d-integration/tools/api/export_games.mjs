// 뽑아서 재생해 볼 판을 만든다. 1번은 첫 차례에 시간을 넘기고(약 90초), 4번은 셋째 핸드에서 나간다. 나머지는 무작위로 끝까지.
// 사용법: node export_games.mjs <서버 주소> <방의 수> <시드> <출력 JSONL>
import { appendFileSync, writeFileSync } from 'node:fs'; import { Server, table, sleep } from './client.mjs';
const [base, rooms, seed, out] = process.argv.slice(2); let x = +seed; const rnd = () => (x = (Math.imul(x, 1664525) + 1013904223) >>> 0) / 2 ** 32; writeFileSync(out, '');
async function one() {
  const srv = new Server(base), t = await table(srv, 4, 2, { levelMinutes: 1 }), sent = new Set(), holes = {}; let slow = false, left = false; const t0 = Date.now();
  const go = (s, i) => { const m = s.state, h = m.hand; for (const q of m.seats) if (q.cards) (holes[h.number] ??= {})[q.seat] = q.cards; const k = i + ':' + h.number + ':' + h.turn; if (!h.legal || h.toAct !== i + 1 || sent.has(k)) return; sent.add(k);
    if (i === 0 && !slow) { slow = true; return; } if (i === 3 && h.number >= 3 && !left) { left = true; s.send({ type: 'leave' }); return; } const L = h.legal, z = L.bet ?? L.raiseTo, r = rnd(); const late = Date.now() - t0 > 130000;
    if (z && r < (late ? .5 : .12)) s.act(L.bet ? 'bet' : 'raise', r < (late ? .4 : .02) ? z.max : z.min); else if (L.fold && r > .8) s.act('fold'); else s.act(L.check ? 'check' : 'call'); };
  t.seats.forEach((s, i) => { s.onstate = () => go(s, i); go(s, i); }); while (!t.seats[0].state.finished && Date.now() - t0 < 400000) await sleep(50); await sleep(800); const fin = t.seats[0].state;
  // 제한 시간에 걸린 판은 아직 진행 중이다. 접속을 닫고 판이 멈춘(ON11) 뒤에 읽어야 뽑은 것과 핸드 수가 같다.
  t.seats.forEach((s) => s.close()); if (!fin.finished) await sleep(20000);
  const hands = (await srv.hands(t.code)).json.hands, actions = {}; for (const h of hands) actions[h.hand] = (await srv.actions(t.code, h.hand)).json.actions; appendFileSync(out, JSON.stringify({ code: t.code, finished: fin.finished, ranks: fin.ranks, hands, actions, holes }) + '\n');
}
await Promise.all(Array.from({ length: +rooms }, () => one().catch((e) => console.log(e.message)))); process.exit(0);
