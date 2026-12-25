import { expect, test } from '@playwright/test';
// 봇과 바로 시작해 1366×650 창에서 내 베팅 금액이 팟 합계를 가리는지 본다(issues/07). 일반 실행의 서버에서 돌린다.
test('낮은 창의 팟 합계', async ({ browser }, info) => {
  const p = await (await browser.newContext({ viewport: { width: 1366, height: 650 } })).newPage(); await p.goto('/'); await p.getByTestId('tab-quick').click(); await p.getByTestId('nickname-input').fill('사람'); await p.getByTestId('home-submit').click(); await expect(p.getByTestId('table')).toBeVisible();
  const end = Date.now() + 60_000; let hit = '';
  while (Date.now() < end && !hit) { hit = await p.evaluate(() => { const box = (e: Element) => e.getBoundingClientRect(), pot = document.querySelector('[data-testid="pot"]'); if (!pot) return ''; for (const b of document.querySelectorAll('[data-testid^="seat-bet-"]')) { const x = box(pot), y = box(b), w = Math.min(x.right, y.right) - Math.max(x.left, y.left), h = Math.min(x.bottom, y.bottom) - Math.max(x.top, y.top); if (w > 1 && h > 1) return `${w.toFixed(0)}×${h.toFixed(0)}`; } return ''; }); if (!hit) { const c = p.locator('[data-testid="action-call"],[data-testid="action-check"]').first(); if (await c.count()) await c.click({ timeout: 300 }).catch(() => {}); await p.waitForTimeout(100); } }
  console.log(`${info.project.name}: 겹친 넓이 ${hit || '없음'}`); await p.screenshot({ path: `${process.env.E2E_OUT}/../low-${info.project.name}.png` });
});
