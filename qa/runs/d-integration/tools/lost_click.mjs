// 범위를 벗어난 금액을 넣은 채 다른 행동 단추를 누르면 첫 클릭이 무시되는지 본다. 누른 채 120ms 뒤에 뗀다.
// 사용법: node lost_click.mjs <R12-01을 여섯 번 만든 start.sh의 출력>     저장소 맨 위가 아니어도 된다
import { readFileSync } from 'node:fs'; import { createRequire } from 'node:module';
const pw = createRequire(new URL('./e2e/package.json', import.meta.url))('@playwright/test');
const l = readFileSync(process.argv[2], 'utf8').match(/http\S+/g);
const run = async (engine, links, value, where, viewport = { width: 1280, height: 800 }) => {
  const b = await pw[engine].launch(), c = await b.newContext({ viewport }), t = [];
  for (const u of links) { const p = await c.newPage(); await p.goto(u); await p.getByTestId('table').waitFor(); t.push(p); }
  const p = t[1], turn = () => p.getByTestId('table').getAttribute('data-turn'), rows = [];
  for (const [i, at100] of [85, 70, 60].entries()) {
    await p.getByTestId('amount-input').click(); await p.getByTestId('amount-input').fill(String(value));
    const button = p.getByTestId('action-check'), at = await button.boundingBox(), before = await turn(); const y = at.y + at.height * (at100 / 100);
    await p.mouse.move(at.x + at.width / 2, y); await p.mouse.down(); await p.waitForTimeout(120); const mid = await button.boundingBox().catch(() => null); await p.mouse.up(); await p.waitForTimeout(500);
    const done = (await turn()) !== before; rows.push(`위에서 ${at100}% 지점: 버튼이 ${Math.round(at.y)} → ${mid ? Math.round(mid.y) : '?'}(높이 ${Math.round(at.height)}), ${done ? '체크됨' : '첫 클릭이 무시됨'}`); if (done) break;
  }
  console.log(`${engine} ${viewport.width}×${viewport.height}, 넣은 금액 ${value}(${where})\n  ${rows.join('\n  ')}`); await b.close();
};
await Promise.all([run('chromium', l.slice(0, 3), 99, '최소 100보다 적음'), run('webkit', l.slice(3, 6), 99, '최소 100보다 적음'), run('chromium', l.slice(6, 9), 100, '범위 안, 비교'), run('webkit', l.slice(9, 12), 100, '범위 안, 비교'),
  run('chromium', l.slice(12, 15), 99, '최소 100보다 적음', { width: 390, height: 844 }), run('webkit', l.slice(15, 18), 99, '최소 100보다 적음', { width: 390, height: 844 })]);
