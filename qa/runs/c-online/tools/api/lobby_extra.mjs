import { Server } from './client.mjs'; const s = new Server(process.argv[2]);
const a = (await s.create('h')).json; await s.cmd(a.code, a.token, 'addBot'); await s.cmd(a.code, a.token, 'leave');
const j = (await s.join(a.code, '새사람')).json; const r = (await s.room(a.code)).json; console.log('봇만 남은 방에 입장 → 방장', r.host, '자리', j.seat, '시작', (await s.cmd(a.code, j.token, 'start')).text);
const b = (await s.create('h')).json; await s.cmd(b.code, b.token, 'leave'); const k = await s.join(b.code, 'x'); console.log('빈 방에 입장 →', k.status, 'host', (await s.room(b.code)).json.host);
