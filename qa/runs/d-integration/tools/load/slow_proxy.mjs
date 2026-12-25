// 부하 도구가 제대로 재는지 보는 TCP 중계. 서버에서 오는 바이트를 늦추거나, 정한 연결에서 11초 늦추거나(late) 버리거나(drop) 끊는다(cut).
// 사용법: node slow_proxy.mjs <듣는 포트> <서버 포트> <늦출 ms> [late|drop|cut] [몇 번째 WebSocket 연결부터 하나]  [몇 초 뒤]
import net from 'node:net';
const [port, target, delay, mode = '', nth = 1, after = 10] = process.argv.slice(2); let ws = 0;
net.createServer((c) => {
  const s = net.connect(+target, '127.0.0.1'); let mine = false, broken = false, late = 0; c.setNoDelay(true); s.setNoDelay(true);
  c.on('data', (d) => { if (!mine && d.includes('Upgrade: websocket') || d.includes('upgrade: websocket')) { if (++ws === +nth) { mine = true; if (mode) setTimeout(() => { if (mode === 'late') { late = 11000; return; } broken = true; if (mode === 'cut') { c.destroy(); s.destroy(); } }, after * 1000); } } s.write(d); });
  s.on('data', (d) => setTimeout(() => { if (!broken && !c.destroyed) c.write(d); }, +delay + late));
  c.on('end', () => s.end()); s.on('end', () => setTimeout(() => c.end(), +delay)); c.on('error', () => s.destroy()); s.on('error', () => c.destroy());
}).listen(+port, '127.0.0.1');
