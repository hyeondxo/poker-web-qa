// 저장소 맨 위에서: node handlog_partial.mjs   (서버는 POKER_HAND_PAUSE_MS=0 POKER_BOT_DELAY_MS=0 으로 켬)
import { execSync } from 'node:child_process';
const B = process.env.BASE ?? 'http://127.0.0.1:8080', sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const dc = (x) => execSync(`docker compose -f compose.dev.yaml ${x} cassandra`, { stdio: 'ignore' });
const get = async (u) => { for (;;) { const r = await fetch(B + u).catch(() => null); if (r?.ok) return r.json(); await sleep(500); } };
const rooms = await Promise.all(Array.from({ length: 30 }, async () => {
  const { code, token } = await (await fetch(B + '/api/rooms', { method: 'POST', body: '{"nickname":"a","quick":true}' })).json();
  const room = { code, seen: {}, done: false }, ws = new WebSocket(`${B.replace('http', 'ws')}/ws/rooms/${code}`); ws.onopen = () => ws.send(JSON.stringify({ type: 'hello', token }));
  ws.onmessage = ({ data }) => { const m = JSON.parse(data), h = m.hand; if (m.type === 'ping') ws.send('{"type":"pong"}'); if (!h) return; room.done = m.finished;
    if (h.over) room.seen[h.number] = h.events.filter((e) => e.type === 'action').length; // 화면이 받은 그 핸드의 행동 수
    if (h.legal) { const z = h.legal.bet ?? h.legal.raiseTo; ws.send(JSON.stringify({ type: 'act', hand: h.number, turn: h.turn, action: z ? (h.legal.bet ? 'bet' : 'raise') : 'call', ...(z && { amount: z.max }) })); } }; // 올인해서 일찍 탈락하고 봇끼리 진행
  return room; }));
await sleep(1500); dc('pause'); await sleep(8000); dc('unpause');
for (let i = 0; i < 60 && !rooms.every((r) => r.done); i++) await sleep(1000); await sleep(1500);
let hands = 0, bad = 0;
for (const r of rooms) for (const [n, want] of Object.entries(r.seen)) { hands++; const got = (await get(`/api/rooms/${r.code}/hands/${n}/actions`)).actions.length; if (got !== want) { bad++; console.log(`${r.code} 핸드 ${n}: 기록의 행동 ${got}개, 실제 ${want}개`); } }
console.log(`핸드 ${hands}개 가운데 행동이 빠진 핸드 ${bad}개`); process.exit(0);
