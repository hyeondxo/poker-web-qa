// 판이 도는 중에 (저장소를 멈추고) 서버를 끈 뒤 다시 켰을 때, 끝난 핸드가 핸드 기록에서 빠지는지 센다.
// 사용법: SERVER_ARGS=<Java 인자 파일> node handlog_restart.mjs <server.sh> <포트> <로그> <compose.dev.yaml> <pause|none> <kill|stop> <핸드 사이 ms> <봇 지연> <판 수> <끄기 전 초>
import { execFileSync } from 'node:child_process';
import { Server, sleep } from './client.mjs';
const [sh, port, log, compose, store, how, pause, bot, count, secs] = process.argv.slice(2), B = `http://127.0.0.1:${port}`, srv = new Server(B);
const dc = (x) => execFileSync('docker', ['compose', '-f', compose, x, 'cassandra'], { stdio: 'ignore' }), server = (...a) => execFileSync('sh', [sh, ...a], { stdio: 'ignore' }), start = () => server('start', port, pause, bot, log, process.env.SERVER_ARGS);
start();
const rooms = await Promise.all(Array.from({ length: +count }, async () => {
  const { code, token } = (await srv.create('a', { quick: true })).json, r = { code, seen: {}, done: false }, ws = new WebSocket(`${B.replace('http', 'ws')}/ws/rooms/${code}`); ws.onerror = () => {}; ws.onopen = () => ws.send(JSON.stringify({ type: 'hello', token }));
  ws.onmessage = ({ data }) => { const m = JSON.parse(data), h = m.hand; if (m.type === 'ping') ws.send('{"type":"pong"}'); if (!h) return; r.done = m.finished; if (h.over) r.seen[h.number] = h.events.filter((e) => e.type === 'action').length;
    if (h.legal) { const L = h.legal; ws.send(JSON.stringify({ type: 'act', hand: h.number, turn: h.turn, action: +pause ? (L.fold ? 'fold' : 'check') : L.check ? 'check' : 'call' })); } };
  return r; }));
await sleep(+secs * 1000); if (store === 'pause') { dc('pause'); await sleep(1500); }
const running = rooms.filter((r) => !r.done).length; server(how, port); await sleep(1500); if (store === 'pause') dc('unpause'); start();
const lost = async () => { const out = []; for (const r of rooms) { let l; for (;;) { l = await srv.hands(r.code).catch(() => null); if (l?.status === 200) break; await sleep(300); } const have = new Set(l.json.hands.map((h) => h.hand)), last = Math.max(...Object.keys(r.seen).map(Number)); const gone = Object.keys(r.seen).map(Number).filter((k) => !have.has(k)); if (gone.length) out.push({ gone, last }); } return out; };
await sleep(3000); const before = await lost(); for (const r of rooms) await srv.room(r.code); await sleep(5000); const after = await lost();
const sum = (x) => x.reduce((a, r) => a + r.gone.length, 0), hands = rooms.reduce((a, r) => a + Object.keys(r.seen).length, 0);
let short = 0; for (const r of rooms) { const have = (await srv.hands(r.code)).json.hands.map((h) => h.hand); for (const k of have.slice(-6)) if (r.seen[k] !== undefined && (await srv.actions(r.code, k)).json.actions.length !== r.seen[k]) short++; }
console.log(`저장소 ${store === 'pause' ? '멈춤' : '정상'}, 서버 ${how === 'kill' ? '강제로' : '정상으로'} 끔, 핸드 사이 ${pause}ms·봇 ${bot}: 판 ${count}(끌 때 진행 중 ${running}), 화면이 끝을 본 핸드 ${hands} / 다시 켠 뒤 빠진 핸드 ${sum(before)}(판 ${before.length}) → 방을 연 뒤 ${sum(after)}(판 ${after.length}), 행동이 모자란 핸드 ${short}`);
if (after.length) console.log('   빠진 번호(그 방의 마지막 핸드):', after.slice(0, 5).map((r) => `${r.gone.join(',')}(${r.last})`).join(' / ')); server('stop', port); process.exit(0);
