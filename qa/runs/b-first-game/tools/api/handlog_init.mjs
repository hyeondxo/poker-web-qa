// 핸드 기록 표의 준비가 첫 사용 때 실패하면 그 뒤에도 계속 실패하는지 본다. 서버를 막 켠 뒤에(핸드 기록을 한 번도 쓰지 않은 상태) 돌린다.
// 인자: <서버 주소> <compose.yaml> <first|control> <지켜볼 초>
//   first: 멈춘 동안의 조회가 핸드 기록의 첫 사용. control: 멈추기 전에 한 번 조회해 둠(비교)
import { execFileSync } from 'node:child_process';
import { Server, table, sleep } from './client.mjs';

const [base, compose, mode, watch] = process.argv.slice(2);
const srv = new Server(base);
const dc = (...a) => execFileSync('docker', ['compose', '-f', compose, ...a], { stdio: 'ignore' });
const show = (r) => `${r.status} ${r.text.slice(0, 60)}`;
const t = await table(srv, 2);
if (mode === 'control') console.log('멈추기 전 핸드 목록:', show(await srv.hands(t.code)));
dc('pause', 'cassandra');
let during;
try { during = await srv.hands(t.code); } finally { dc('unpause', 'cassandra'); }
console.log('멈춘 동안 핸드 목록:', show(during));
const t0 = Date.now(), sec = () => ((Date.now() - t0) / 1000).toFixed(0) + '초';
for (;;) { const r = await srv.create('b'); if (r.status === 200) break; await sleep(300); }
console.log('다시 켠 뒤 방 만들기 200:', sec());
// 저장소가 돌아온 뒤 핸드 하나를 끝낸다.
const h = t.seats[0].state.hand; t.seats[h.toAct - 1].act('fold');
await t.seats[0].until((s) => s.state.hand.over || s.state.hand.number > 1); console.log('핸드 1이 끝남(게임은 진행됨):', sec());
const seen = {};
while (Date.now() - t0 < watch * 1000) { const r = await srv.hands(t.code); const k = r.status + (r.status === 200 ? ` 핸드 ${r.json.hands.map((x) => x.hand).join()}` : ' ' + r.text); (seen[k] ??= [sec()])[1] = sec(); await sleep(2000); }
for (const [k, [a, b]] of Object.entries(seen)) console.log(`핸드 목록 ${a}~${b ?? a}: ${k}`);
const other = await table(srv, 2); console.log('새로 만든 방의 핸드 목록:', show(await srv.hands(other.code)), '/ 행동 목록:', show(await srv.actions(t.code, 1)));
console.log('방 코드', t.code);
process.exit(0);
