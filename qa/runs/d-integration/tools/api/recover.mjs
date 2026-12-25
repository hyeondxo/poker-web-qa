// Cassandra가 돌아온 뒤 방이 언제 다시 쓸 수 있게 되는지 잰다. 인자: <서버 주소> <compose.yaml> <pause|stop> <멈춰 둘 초> <지켜볼 초> [판 수]
import { execFileSync } from 'node:child_process'; import { Server, Seat, table, sleep } from './client.mjs';
const [base, compose, how, secs, watch, count = 4] = process.argv.slice(2); const srv = new Server(base);
const dc = (...a) => execFileSync('docker', ['compose', '-f', compose, ...a], { stdio: 'ignore' });
const ts = []; for (let k = 0; k < +count; k++) { const t = await table(srv, 3); const i = t.seats.findIndex((s, q) => s.state.hand.toAct === q + 1); ts.push({ t, i }); }
const idle = await table(srv, 3); // 멈춘 동안 아무것도 하지 않은 방
const hms = () => new Date().toTimeString().slice(0, 8);
console.log(hms(), '멈춤'); dc(how, 'cassandra'); for (const x of ts) x.t.seats[x.i].act('call'); await sleep(secs * 1000); how === 'pause' ? dc('unpause', 'cassandra') : dc('up', '-d', '--wait', 'cassandra'); const t0 = Date.now(); console.log(hms(), '다시 켬');
const sec = () => ((Date.now() - t0) / 1000).toFixed(0) + '초'; for (const x of ts) { x.n = x.t.seats.map((s) => s.raw.length); }
while (Date.now() - t0 < watch * 1000) {
  await Promise.all([...ts, { t: idle, idle: true }].map(async (x) => {
    x.old ??= !x.idle && x.t.seats.some((s, k) => s.raw.length > x.n[k]) ? sec() : undefined; if (x.idle && !x.acted) { x.acted = true; const i = x.t.seats.findIndex((s, q) => s.state.hand.toAct === q + 1); x.t.seats[i].act('call'); await sleep(1500); console.log('쉬던 방의 콜', x.t.seats[i].state.hand.turn > 1 ? '처리됨' : '답 없음'); }
    if (!x.get) { const r = await fetch(`${base}/api/rooms/${x.t.code}`, { signal: AbortSignal.timeout(8000) }).then((q) => q.status, (e) => e.name); x.tries = [...(x.tries ?? []), r]; if (r === 200) x.get = sec(); }
    if (!x.ws) { const s = new Seat(base, x.t.code, x.t.seats[0].token); await s.open().catch(() => {}); await s.until((q) => q.state || q.closed, 3000).catch(() => {}); if (s.state) { x.ws = sec(); x.turn = s.state.hand.turn; } s.close(); }
  })); if ([...ts].every((x) => x.old && x.get && x.ws)) break; await sleep(1000);
}
for (const x of [...ts, { t: idle, ...{} }].slice(0, ts.length)) console.log(x.t.code, '열려 있던 연결에 상태가 다시 옴:', x.old ?? `${watch}초 안에 안 옴`, '| HTTP 조회:', x.get ?? '안 됨', '| 새 접속:', x.ws ?? '안 됨', '| 차례 번호', x.turn, '| 조회 답', [...new Set(x.tries)].join(','), '| 연결', x.t.seats.map((s) => s.closed?.code ?? '유지').join());
process.exit(0);
