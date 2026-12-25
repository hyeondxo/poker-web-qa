// 시간 초과가 일어나는 때를 방 N개에서 벽시계와 단조 시계로 함께 잰다(약 92초).  사용법: node timeout_exact.mjs <서버 주소> <N>
import { Server, table } from './client.mjs';
const [base, n] = process.argv.slice(2), srv = new Server(base);
const one = async () => { const t = await table(srv, 3), s = t.seats.find((x, i) => x.state.hand.toAct === i + 1), h = s.state.hand, at = s.at, p = performance.now(), off = 30000 - h.turnRemainingMs; await s.until((x) => x.state.hand.turn !== h.turn, 95000, '초과'); const r = [performance.now() - p + off, Date.now() - at + off].map(Math.round); t.seats.forEach((x) => x.close()); return r; };
const r = await Promise.all(Array.from({ length: +n }, one)); const mm = (i) => { const v = r.map((x) => x[i]); return `${Math.min(...v)}~${Math.max(...v)}ms`; }; console.log(`방 ${n}개, 읽은 때부터 ${mm(0)}, 상태를 받은 때부터 ${mm(1)}`); process.exit(0);
