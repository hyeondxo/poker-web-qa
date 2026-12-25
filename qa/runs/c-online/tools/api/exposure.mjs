// 노출과 차단. (1) 테스트 모드가 꺼진 서버에서 /api/test 아래가 모두 404인지 (2) 여러 판에서 자리마다 받은 모든 메시지에 남의 손패, 덱, 토큰이 있는지
// 사용법: node exposure.mjs closed <서버 주소>  |  node exposure.mjs scenario <테스트 모드 서버 주소> <SEC-01 시나리오.json>
import { readFileSync } from 'node:fs';
import http from 'node:http';
import { Seat } from './client.mjs';
import { replay } from './scenario.mjs';
const [mode, base, file] = process.argv.slice(2);
const raw = (method, path, body, headers = {}) => new Promise((ok, no) => { const u = new URL(base); const r = http.request({ host: u.hostname, port: u.port, method, path, headers }, (x) => { let t = ''; x.on('data', (c) => (t += c)); x.on('end', () => ok({ status: x.statusCode, text: t })); }); r.on('error', no); if (body) r.write(body); r.end(); });
if (mode === 'closed') {
  const body = JSON.stringify({ formatVersion: 1, name: 'x', seats: [{ seat: 1, stack: 3000 }, { seat: 2, stack: 3000 }], button: 1, level: 2, hands: [{ deck: [], events: [] }] });
  const paths = ['/api/test', '/api/test/', '/api/test/scenarios', '/api/test/scenarios/', '/api/test/scenarios?stopAt=a', '/api/test//scenarios', '/api//test/scenarios', '//api/test/scenarios', '/api/%74est/scenarios', '/api/test%2Fscenarios', '/API/TEST/scenarios', '/api/x/../test/scenarios', '/assets/../api/test/scenarios', '/api/test/state', '/api/test/rooms', '/api/test/scenarios/ABC234'];
  const count = {}, odd = []; for (const p of paths) for (const m of ['GET', 'POST', 'PUT', 'DELETE', 'PATCH', 'HEAD', 'OPTIONS']) for (const h of [{}, { 'content-type': 'application/json' }, { 'x-http-method-override': 'POST', 'x-test-mode': 'on' }]) { const r = await raw(m, p, ['GET', 'HEAD'].includes(m) ? null : body, h).catch((e) => ({ status: e.code, text: '' })); count[r.status] = (count[r.status] ?? 0) + 1; if (r.status !== 404) odd.push(`${m} ${p} ${r.status} ${r.text.slice(0, 60)}`); }
  console.log('요청', paths.length * 7 * 3, '상태별', JSON.stringify(count)); console.log([...new Set(odd)].slice(0, 20).join('\n')); console.log('설정', (await raw('GET', '/api/config')).text);
  const files = ['/../server.args', '/assets/../../etc/passwd', '/assets/%2e%2e/%2e%2e/etc/passwd', '/assets/..%2f..%2fetc%2fpasswd', '/server/test-mode.conf', '/assets/']; for (const p of files) { const r = await raw('GET', p); console.log('파일', p, r.status, JSON.stringify(r.text.slice(0, 40))); }
} else {
  // 첫 핸드만 재생한 상태에서 자리 셋을 붙이고 나머지를 직접 보내며 모든 메시지를 모은다.
  const sc = JSON.parse(readFileSync(file, 'utf8')), deals = sc.hands.map((h) => h.deck); const hole = (d) => ({ 2: [d[0], d[3]], 3: [d[1], d[4]], 1: [d[2], d[5]] });
  const first = structuredClone(sc); const ev = first.hands.flatMap((h, i) => h.events.map((e) => ({ ...e, h: i }))); first.hands = [{ deck: sc.hands[0].deck, events: [] }];
  const r = await replay(base, first); const code = r.json.code, seats = {}; for (const [k, v] of Object.entries(r.json.links)) { seats[k] = new Seat(base, code, v.split('#')[1]); await seats[k].open(); await seats[k].until((x) => x.state?.hand); }
  for (const e of ev.filter((x) => x.h === 0)) { const s = seats[e.seat]; await s.until((x) => x.state.hand.toAct === e.seat, 5000, '차례'); const no = await s.tryAct({ type: 'act', hand: 1, turn: s.state.hand.turn, action: e.action, ...(e.amount ? { amount: e.amount } : {}) }); if (no) throw new Error(no); }
  await seats[1].until((x) => x.state.hand.over, 5000); await new Promise((f) => setTimeout(f, 300));
  const H = hole(deals[0]), board = deals[0].slice(6); let leaks = 0, control = 0, msgs = 0; const boardAt = { preflop: 0, flop: 3, turn: 4, river: 5 };
  for (const k of ['1', '2', '3']) for (const t of seats[k].raw) { msgs++; const m = JSON.parse(t); if (m.hand?.number !== 1) continue; for (const o of ['1', '2', '3']) for (const c of H[o]) { const seen = t.includes(`"${c}"`); if (o === k) control += seen; else if (seen && !(o === '2' && m.hand.over)) { leaks++; console.log('노출', k, '에게', o, c); } } for (const [i, c] of board.entries()) if (t.includes(`"${c}"`) && i >= boardAt[m.hand.street]) { leaks++; console.log('안 나온 보드', c, m.hand.street); } for (const o of ['1', '2', '3']) if (t.includes(seats[o].token)) { leaks++; console.log('토큰'); } }
  const hands = await (await fetch(`${base}/api/rooms/${code}/hands`)).text(), acts = await (await fetch(`${base}/api/rooms/${code}/hands/1/actions`)).text(), room = await (await fetch(`${base}/api/rooms/${code}`)).text();
  for (const o of ['1', '2', '3']) { for (const c of H[o]) if ((hands + acts + room).includes(`"${c}"`)) { leaks++; console.log('HTTP에 손패', c); } if ((hands + acts + room).includes(seats[o].token)) leaks++; }
  console.log(`메시지 ${msgs}, 노출 ${leaks}, 찾는 방법 확인(자기 패가 보인 횟수) ${control}`); process.exit(leaks ? 1 : 0);
}
