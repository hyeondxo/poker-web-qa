import { execFileSync } from 'node:child_process';
import { expect, test } from '@playwright/test';
// 저장소가 꺼진 동안 화면에서 폴드한다. 저장되지 않은 행동은 사라지고 같은 차례가 이어진다(server/README "저장과 복구").
// 저장소가 돌아온 뒤 같은 차례인데 버튼을 다시 누를 수 있는지 본다. 방 여러 개로 한 번에 본다. QA_REPO에 저장소 폴더를 준다.
const dc = (...a: string[]) => execFileSync('docker', ['compose', '-f', 'compose.dev.yaml', ...a, 'cassandra'], { cwd: process.env.QA_REPO, stdio: 'ignore' });
const bar = () => { const b = document.querySelector<HTMLButtonElement>('[data-testid="action-fold"]'), t = document.querySelector<HTMLElement>('[data-testid="table"]');
  return { step: `${t?.dataset.hand}:${t?.dataset.turn}`, fold: b ? (b.disabled ? '꺼짐' : '켜짐') : '없음', offline: !!document.querySelector('[data-testid="offline"]') }; };
test('저장소가 꺼진 동안 누른 행동', async ({ browser }, info) => {
  test.setTimeout(150_000);
  const n = Number(process.env.ROOMS ?? 10);
  const pages = await Promise.all(Array.from({ length: n }, async () => {
    const page = await (await browser.newContext()).newPage();
    await page.goto('/'); await page.getByTestId('tab-new').click(); await page.getByTestId('nickname-input').fill('방장'); await page.getByTestId('home-submit').click();
    const code = (await page.getByTestId('room-code').innerText()).trim();
    const guest = await (await browser.newContext()).newPage();
    await guest.goto(`/t/${code}`); await guest.getByTestId('nickname-input').fill('손님'); await guest.getByTestId('home-submit').click(); await expect(guest.getByTestId('lobby')).toBeVisible();
    await page.getByTestId('start-button').click(); await expect(page.getByTestId('table')).toBeVisible(); await expect(guest.getByTestId('table')).toBeVisible();
    return (await page.getByTestId('action-fold').count()) ? page : guest;
  }));
  for (const p of pages) await expect(p.getByTestId('action-fold')).toBeEnabled();
  const before = await Promise.all(pages.map((p) => p.evaluate(bar)));
  dc(process.env.HOW ?? 'stop');
  await Promise.all(pages.map((p) => p.getByTestId('action-fold').click()));
  await pages[0].waitForTimeout(3000);
  dc(process.env.HOW === 'pause' ? 'unpause' : 'start');
  // 저장소가 답할 때까지 기다린 뒤 15초 더 본다.
  await expect.poll(async () => (await pages[0].request.post('/api/rooms', { data: { nickname: 'x' } })).status(), { timeout: 60_000 }).toBe(200);
  await pages[0].waitForTimeout(15_000);
  const after = await Promise.all(pages.map((p) => p.evaluate(bar)));
  const lost = after.map((a, i) => ({ ...a, i })).filter((a) => a.step === before[a.i].step);
  const stuck = lost.filter((a) => a.fold !== '켜짐');
  console.log(`${info.project.name}: 방 ${n}개, 행동이 사라져 같은 차례인 방 ${lost.length}개, 그중 버튼을 누를 수 없는 방 ${stuck.length}개 ${JSON.stringify(stuck.slice(0, 2))}`);
  if (stuck.length) {
    const p = pages[stuck[0].i];
    await p.screenshot({ path: `${process.env.E2E_OUT}/../lost-${info.project.name}.png` });
    await p.reload(); await expect(p.getByTestId('table')).toBeVisible(); await p.waitForTimeout(500);
    console.log(`  새로고침하면: ${JSON.stringify(await p.evaluate(bar))}`);
  }
  expect(stuck.length).toBe(0);
});
