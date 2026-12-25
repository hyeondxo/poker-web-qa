// 여섯 자리에 같은 봇이 앉은 판을 테스트 모드의 서버에서 끝까지 진행하고 핸드 기록을 모은다. 사람은 칩 없이 구경하는 7번 자리에만 있다.
// 첫 버튼은 1~6번에 똑같이 나누고, 첫 핸드의 덱은 여기서 무작위로 넣는다. 그 뒤의 덱은 서버가 섞는다.
// 사용법: node bot_games.mjs <서버 주소> <판 수(6의 배수)> <동시에 도는 판> <레벨 초> <출력 접두어> <파일 수>    출력: <접두어>-<번호>.jsonl
import { randomInt } from 'node:crypto'; import { appendFileSync, writeFileSync } from 'node:fs';
import { Seat, Server, sleep } from './client.mjs'; import { replay } from './scenario.mjs';
const [base, games, par, level, out, files] = process.argv.slice(2); for (let i = 0; i < +files; i++) writeFileSync(`${out}-${i}.jsonl`, '');
const cards = [...'23456789TJQKA'].flatMap((r) => [...'cdhs'].map((s) => r + s));
const deck = () => { const d = [...cards]; for (let i = 51; i > 0; i--) { const j = randomInt(i + 1); [d[i], d[j]] = [d[j], d[i]]; } return d; };
const sum = { games: 0, hands: 0, unfinished: 0, errors: 0 }; let next = 0; const t0 = Date.now();
const ask = async (f) => { for (let k = 0; ; k++) { const r = await f().catch((e) => ({ status: 0, text: e.message })); if (r.status === 200) return r.json; if (k > 20) throw new Error('조회 실패 ' + r.status + r.text); sum.retried = (sum.retried ?? 0) + 1; await sleep(500); } };
async function one(id) {
  const srv = new Server(base), button = id % 6 + 1;
  const sc = { formatVersion: 1, name: 'bots', seats: [1, 2, 3, 4, 5, 6].map((seat) => ({ seat, stack: 3000, kind: 'bot' })).concat({ seat: 7, stack: 0, kind: 'human' }), button, level: 1, levelDurationSec: +level, hands: [{ deck: deck(), events: [] }] };
  const r = await replay(base, sc); if (r.status !== 200) throw new Error(r.status + r.text.slice(0, 300));
  const code = r.json.code, s = new Seat(base, code, r.json.links['7'].split('#')[1]), holes = {}, events = {}; let last = Date.now();
  s.onstate = (m) => { last = Date.now(); s.raw.length = 0; const h = m.hand; if (!h?.over) return; events[h.number] = h.events; for (const e of h.events) { if (e.type === 'reveal') for (const q of e.hands) (holes[h.number] ??= {})[q.seat] = q.cards; if (e.type === 'show') (holes[h.number] ??= {})[e.seat] = e.cards; } };
  await s.open(); while (!s.state?.finished) { await sleep(20); if (Date.now() - last > 30000) { sum.unfinished++; console.log('멈춤', id, s.state?.hand?.number); break; } }
  const m = s.state, n = m.hand.number; let hands; for (let k = 0; k < 40; k++) { hands = (await ask(() => srv.hands(code))).hands; if (hands.length >= n) break; await sleep(250); }
  const actions = {}; for (const h of hands) { actions[h.hand] = (await ask(() => srv.actions(code, h.hand))).actions; srv.http.length = 0; } s.close();
  sum.games++; sum.hands += hands.length;
  appendFileSync(`${out}-${id % files}.jsonl`, JSON.stringify({ code: 'g' + id, button, total: 18000, lastHand: n, hands, actions, holes, events, ranks: m.ranks, finished: m.finished, lastStacks: Object.fromEntries(m.seats.map((q) => [q.seat, q.stack])) }) + '\n');
  if (sum.games % 100 === 0) console.log(sum.games, sum.hands, Math.round((Date.now() - t0) / 1000) + '초');
}
await Promise.all(Array.from({ length: +par }, async () => { while (next < +games) { const id = next++; await one(id).catch((e) => { sum.errors++; console.log('오류', id, e.message.slice(0, 300)); }); } }));
console.log(JSON.stringify(sum), Math.round((Date.now() - t0) / 1000) + '초'); process.exit(sum.errors || sum.unfinished ? 1 : 0);
