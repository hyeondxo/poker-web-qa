// 테스트 모드에 같은 시나리오를 동시에 N개 넣고 성공한 수와, 그동안 보통의 주소가 답한 시간을 잰다. 서버를 막 켠 뒤에 돌린다.
// 사용법: node bench_parallel.mjs <서버 주소> <N>
import { replay } from './scenario.mjs';
const [base, n] = process.argv.slice(2);
const body = { formatVersion: 1, name: 'parallel', seats: [{ seat: 1, stack: 3000 }, { seat: 2, stack: 3000 }], button: 1, level: 2, hands: [{ deck: [], events: [{ type: 'action', seat: 1, action: 'fold' }] }] };
let worst = 0, stop = false;
const probe = (async () => { while (!stop) { const t = Date.now(); await fetch(base + '/api/config', { signal: AbortSignal.timeout(60000) }).then((r) => r.text()).catch(() => {}); worst = Math.max(worst, Date.now() - t); await new Promise((r) => setTimeout(r, 100)); } })();
const t0 = Date.now(); const r = await Promise.all(Array.from({ length: +n }, () => replay(base, body))); const ms = Date.now() - t0; stop = true; await probe;
const count = {}; for (const x of r) { const k = x.status === 200 ? '200' : x.text.slice(0, 120); count[k] = (count[k] ?? 0) + 1; }
console.log(`동시에 ${n}개: ${ms}ms, 결과 ${JSON.stringify(count)}, 그동안 /api/config의 가장 늦은 답 ${worst}ms`);
