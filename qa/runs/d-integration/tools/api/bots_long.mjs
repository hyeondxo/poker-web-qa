// 사람이 일찍 탈락하고 봇만 남은 판이 끝날 때까지 지켜본다. 진행이 멈춘 것인지 긴 것인지 마지막 핸드의 시각과 번호로 가린다.
// 사용법: node bots_long.mjs <서버 주소> <레벨 분> <방의 수> <봇 수> <지켜볼 분> <출력 JSONL>
import { appendFileSync, writeFileSync } from 'node:fs';
import { Server, table, sleep } from './client.mjs';
const [base, level, rooms, bots, minutes, out] = process.argv.slice(2); const srv = new Server(base); writeFileSync(out, '');
async function one() {
  const t = await table(srv, 1, +bots, { levelMinutes: +level }), s = t.seats[0]; const t0 = Date.now(); let outAt = null, outHand = null, last = t0, lastHand = 0, gap = 0, fin = null; const curve = [], sent = new Set();
  const look = () => { const m = s.state, h = m.hand; s.raw.length = 0; const now = Date.now(); if (h.number !== lastHand) { gap = Math.max(gap, outAt ? now - last : 0); lastHand = h.number; last = now; if (h.number % 250 === 0) curve.push([h.number, now - t0, h.bigBlind, m.seats.filter((q) => q.stack || q.bet).length]); }
    if (!outAt && m.ranks['1'] !== undefined) { outAt = now; outHand = h.number; } if (m.finished && !fin) fin = now;
    const k = h.number + ':' + h.turn; if (h.legal && h.toAct === 1 && !sent.has(k)) { sent.add(k); const z = h.legal.bet ?? h.legal.raiseTo; if (z) s.act(h.legal.bet ? 'bet' : 'raise', z.max); else s.act(h.legal.callTo !== null ? 'call' : 'check'); } };
  s.onstate = look; look(); while (!fin && Date.now() - t0 < minutes * 60000) await sleep(100);
  const r = { level: +level, bots: +bots, finished: !!fin, won: s.state.ranks['1'] === 1, hands: lastHand, outHand, outMs: outAt && outAt - t0, totalMs: (fin ?? Date.now()) - t0, sinceLastHandMs: Date.now() - last, longestGapMs: gap, bigBlind: s.state.hand.bigBlind, levelNumber: s.state.level.number, left: s.state.seats.filter((q) => q.stack).length, curve };
  appendFileSync(out, JSON.stringify(r) + '\n'); s.close();
}
await Promise.all(Array.from({ length: +rooms }, () => one().catch((e) => console.log('오류', e.message))));
