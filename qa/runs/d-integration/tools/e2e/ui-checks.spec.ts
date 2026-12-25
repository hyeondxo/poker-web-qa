import { expect, test, type Page } from '@playwright/test';
// @ts-expect-error 형 정보가 없는 도구
import { Server, Seat, table } from '../api/client.mjs';
import { attach } from './attach';

// 화면의 금액, 범위, 단축키, 자리, 색, 새로고침, 초대 링크를 확인한다. 상황은 API로 만들고 확인할 자리만 화면으로 연다.
// 어긋나도 멈추지 않고 한 번에 보이게 expect.soft를 쓴다.
const base = process.env.E2E_BASE_URL ?? 'http://localhost:5173';
const srv = () => new Server(base);
const open = async (page: Page, t: any, seat: number) => { await attach(page, t.seats[seat - 1]); await page.goto(`/t/${t.code}#${t.seats[seat - 1].token}`); await expect(page.getByTestId('table')).toBeVisible(); };
const actor = (t: any) => t.seats[0].state.hand.toAct as number;
const go = async (t: any, action: string, amount?: number) => { const s = t.seats[actor(t) - 1]; const h = s.state.hand; const r = await s.tryAct({ type: 'act', hand: h.number, turn: h.turn, action, ...(amount ? { amount } : {}) }); if (r) throw new Error(`${action} ${amount}: ${r}`); const n = s.state.hand; for (const q of t.seats) await q.until((x: any) => x.state.hand.number === n.number && x.state.hand.turn >= n.turn); };
const num = async (page: Page, id: string) => Number((await page.getByTestId(id).innerText()).replace(/[^0-9]/g, ''));
const value = async (page: Page) => Number(await page.getByTestId('amount-input').inputValue());

/** 설계서 5절의 식을 서버가 보낸 상태로 따로 계산한다. */
function presets(state: any) {
  const me = state.seats.find((s: any) => s.seat === state.you), l = state.hand.legal, r = l.bet ?? l.raiseTo;
  const total = l.callTo ?? me.bet, pot = state.hand.pot + total - me.bet, fit = (x: number) => Math.min(r.max, Math.max(r.min, x));
  return { min: r.min, half: fit(total + Math.floor(pot / 2)), 'three-quarter': fit(total + Math.floor((pot * 3) / 4)), pot: fit(total + pot), 'all-in': r.max } as Record<string, number>;
}
async function checkBar(page: Page, t: any, label: string) {
  const seat = actor(t), st = t.seats[seat - 1].state, l = st.hand.legal, r = l.bet ?? l.raiseTo, me = st.seats[seat - 1];
  await expect(page.getByTestId('table')).toHaveAttribute('data-turn', String(st.hand.turn));
  await expect.soft(page.getByTestId('action-fold'), label).toHaveCount(l.fold ? 1 : 0); await expect.soft(page.getByTestId('action-check'), label).toHaveCount(l.check ? 1 : 0);
  if (l.callTo !== null) expect.soft(Number((await page.getByTestId('action-call').innerText()).replace('F2', '').replace(/[^0-9]/g, '')), `${label} 콜 금액`).toBe(l.callTo - me.bet);
  const seen: Record<string, number> = {}, want = presets(st);
  for (const k of Object.keys(want)) { await page.getByTestId(`preset-${k}`).click(); seen[k] = await value(page); const b = page.getByTestId(l.bet ? 'action-bet' : 'action-raise'); expect.soft(Number((await b.innerText()).replace('F3', '').replace(/[^0-9]/g, '')), `${label} ${k} 버튼 글자`).toBe(want[k]); }
  expect.soft(seen, `${label} 비율 버튼`).toEqual(want);
  expect.soft([await page.getByTestId('amount-input').getAttribute('data-min'), await page.getByTestId('amount-input').getAttribute('data-max')], `${label} 범위`).toEqual([String(r.min), String(r.max)]);
  console.log(`${label}: 팟 ${st.hand.pot} 콜 총액 ${l.callTo} 낸 금액 ${me.bet} → ${JSON.stringify(seen)}`);
}

test('비율 버튼과 버튼의 금액', async ({ browser }) => {
  const t = await table(srv(), 3); const pages: Page[] = []; for (let i = 1; i <= 3; i++) { const p = await (await browser.newContext()).newPage(); await open(p, t, i); pages.push(p); }
  const bar = (label: string) => checkBar(pages[actor(t) - 1], t, label);
  await bar('프리플랍 첫 차례'); await go(t, 'raise', 177); await bar('177 레이즈를 받은 SB'); await go(t, 'raise', 500); await bar('500 레이즈를 받은 BB'); await go(t, 'call'); await go(t, 'call');
  await bar('플랍 첫 차례'); await go(t, 'bet', 333); await bar('333 벳을 받음'); await go(t, 'raise', 1111); await bar('1,111 레이즈를 받음(칩 2,500)');
  for (const p of pages) await p.context().close();
});

test('슬라이더와 직접 입력의 경계', async ({ page }) => {
  const t = await table(srv(), 3); const seat = actor(t) % 3 + 1; await go(t, 'raise', 300); expect(actor(t)).toBe(seat); await open(page, t, seat);
  const input = page.getByTestId('amount-input'), raise = page.getByTestId('action-raise'), slider = page.getByTestId('amount-slider'), turn = await page.getByTestId('table').getAttribute('data-turn');
  await slider.focus(); await page.keyboard.press('Home'); expect.soft(await value(page), '슬라이더 왼쪽 끝').toBe(550); await page.getByTestId('amount-minus').click(); expect.soft(await value(page), '왼쪽 끝에서 −').toBe(550);
  await slider.focus(); await page.keyboard.press('End'); expect.soft(await value(page), '슬라이더 오른쪽 끝').toBe(3000); await page.getByTestId('amount-plus').click(); expect.soft(await value(page), '오른쪽 끝에서 +').toBe(3000);
  await page.getByTestId('preset-min').click(); await page.getByTestId('amount-plus').click(); expect.soft(await value(page), '+는 빅 블라인드만큼').toBe(600); await page.getByTestId('amount-minus').click(); expect.soft(await value(page)).toBe(550);
  for (const bad of ['549', '3001', '0', '-600', '600.5', '', 'abc', '99999999999999999999']) {
    await input.fill('').catch(() => {}); await input.pressSequentially(bad); const v = await input.inputValue(); const enabled = await raise.isEnabled(); const hint = await page.getByTestId('amount-hint').count(); console.log(`입력 "${bad}" → 칸 "${v}", 레이즈 ${enabled ? '켜짐' : '꺼짐'}, 안내 ${hint}`);
    if (['549', '3001', '0', '', '99999999999999999999'].includes(bad)) expect.soft(enabled, `"${bad}"이면 레이즈가 꺼짐`).toBe(false);
    if (!enabled) { await page.keyboard.press('F3'); await page.waitForTimeout(150); expect.soft(await page.getByTestId('table').getAttribute('data-turn'), 'F3도 보내지 않음').toBe(turn); }
  }
  await input.fill('549'); await input.blur(); expect.soft(await value(page), '549에서 포커스를 옮김').toBe(550); await input.fill('3001'); await input.blur(); expect.soft(await value(page), '3001에서 포커스를 옮김').toBe(3000);
  await input.fill('550'); await input.press('Enter'); await page.waitForTimeout(200); console.log('Enter를 누르면 차례', turn, '→', await page.getByTestId('table').getAttribute('data-turn'));
  if (await raise.count()) await raise.click(); await expect(page.getByTestId(`seat-stack-${seat}`)).toHaveText('2,450'); expect(t.seats[seat - 1].state.seats[seat - 1].bet).toBe(550);
});

test('F1, F2, F3 키', async ({ browser }) => {
  const t = await table(srv(), 3); const pages: Page[] = []; for (let i = 1; i <= 3; i++) { const p = await (await browser.newContext()).newPage(); await open(p, t, i); pages.push(p); }
  const press = async (key: string, before?: (p: Page) => Promise<void>) => { const s = actor(t), p = pages[s - 1], n = t.seats[0].state.hand.turn; await expect(p.getByTestId('table')).toHaveAttribute('data-turn', String(n)); if (before) await before(p); await p.waitForTimeout(100); /* 화면이 그려진 직후 몇 ms 안의 키는 받지 못한다. 사람의 속도로 누른다. */ await p.keyboard.press(key); await t.seats[0].until((x: any) => x.state.hand.turn > n || x.state.hand.over, 4000, key); return t.seats[0].state.hand.events.filter((e: any) => e.type === 'action').at(-1); };
  const other = pages[actor(t) % 3]; await other.keyboard.press('F1'); await other.waitForTimeout(300); expect.soft(t.seats[0].state.hand.turn, '남의 차례에 F1').toBe(1);
  expect.soft(await press('F3', async (p) => { await p.getByTestId('amount-input').fill('222'); }), 'F3 레이즈(입력 칸에 포커스)').toMatchObject({ action: 'raise', amount: 222 });
  expect.soft(await press('F2'), 'F2 콜').toMatchObject({ action: 'call' }); expect.soft(await press('F2'), 'F2 콜').toMatchObject({ action: 'call' }); expect.soft(t.seats[0].state.hand.street).toBe('flop');
  const s = actor(t), p = pages[s - 1]; await expect(p.getByTestId('action-check')).toBeVisible(); await p.keyboard.press('F1'); await p.waitForTimeout(300); expect.soft(t.seats[0].state.hand.toAct, '체크할 수 있을 때 F1은 아무 일도 없음').toBe(s);
  expect.soft(await press('F2'), 'F2 체크').toMatchObject({ action: 'check' }); expect.soft(await press('F3'), 'F3 벳').toMatchObject({ action: 'bet' }); expect.soft(await press('F1'), 'F1 폴드').toMatchObject({ action: 'fold' });
  for (const q of pages) await q.context().close();
});

test('거절 메시지', async ({ page }) => {
  const t = await table(srv(), 2); const seat = actor(t); let spoil = true;
  await page.routeWebSocket(/\/ws\/rooms\//, (ws) => { const up = ws.connectToServer(); ws.onMessage((m) => { const j = JSON.parse(String(m)); if (j.type === 'act' && spoil) j.amount = 9999; up.send(JSON.stringify(j)); }); });
  await open(page, t, seat); await page.getByTestId('action-raise').click(); await expect(page.getByTestId('rejection')).toHaveAttribute('data-reason', 'INSUFFICIENT_CHIPS'); await expect.soft(page.getByTestId('rejection')).toBeVisible(); console.log('거절 글:', await page.getByTestId('rejection').innerText());
  const box = await page.getByTestId('rejection').boundingBox(); expect.soft(box!.y >= 0 && box!.y + box!.height <= 800, '거절 글이 화면 안에 있음').toBe(true); await expect.soft(page.getByTestId('action-raise'), '거절 뒤 다시 누를 수 있음').toBeEnabled(); if (test.info().project.name === 'chromium') await page.screenshot({ path: `${process.env.E2E_OUT}/rejection.png` });
  spoil = false; await page.getByTestId('action-raise').click(); await expect.soft(page.getByTestId('rejection')).toHaveCount(0);
});

test('내 자리는 아래 가운데, 무늬 색, 새로고침, 노출', async ({ browser }) => {
  const colors: Record<string, Set<string>> = {};
  for (const n of [2, 3, 6]) {
    const t = await table(srv(), n); for (let i = 1; i <= n; i++) {
      const p = await (await browser.newContext()).newPage(); await open(p, t, i); const boxes = await Promise.all(Array.from({ length: n }, async (_, k) => (await p.getByTestId(`seat-${k + 1}`).boundingBox())!)); const tb = (await p.getByTestId('board').boundingBox())!;
      const mine = boxes[i - 1]; expect.soft(Math.abs(mine.x + mine.width / 2 - (tb.x + tb.width / 2)), `${n}명 ${i}번: 가운데`).toBeLessThan(12); expect.soft(boxes.every((b, k) => k === i - 1 || b.y + b.height / 2 < mine.y + mine.height / 2), `${n}명 ${i}번: 가장 아래`).toBe(true);
      // 다음 번호가 시계 방향(내 왼쪽, 화면의 왼쪽)에 있어야 한다.
      if (n > 2) { const next = boxes[i % n]; expect.soft(next.x + next.width / 2, `${n}명 ${i}번: 다음 자리는 왼쪽`).toBeLessThan(mine.x + mine.width / 2); }
      for (const [k, b] of boxes.entries()) expect.soft(b.x >= 0 && b.y >= 0 && b.x + b.width <= 1280 && b.y + b.height <= 800, `${n}명 ${i}번 화면의 ${k + 1}번 자리가 화면 안`).toBe(true);
      for (const [c, bg] of await p.evaluate(() => [...document.querySelectorAll<HTMLElement>('[data-card]')].filter((e) => e.dataset.card).map((e) => [e.dataset.card!, getComputedStyle(e).backgroundColor + ' ' + getComputedStyle(e).backgroundImage]))) (colors[c[1]] ??= new Set()).add(bg);
      const html = await p.content(); const others = t.seats.flatMap((s: any, k: number) => k === i - 1 ? [] : s.state.seats[k].cards); expect.soft(others.filter((c: string) => html.includes(`"${c}"`)), '남의 손패가 HTML에 없음').toEqual([]); expect.soft(t.seats[i - 1].state.seats[i - 1].cards.every((c: string) => html.includes(`"${c}"`)), '찾는 방법 확인: 내 손패는 HTML에 있음').toBe(true); expect.soft(t.seats.some((s: any, k: number) => k !== i - 1 && html.includes(s.token)), '남의 토큰이 HTML에 없음').toBe(false);
      if (i === 1) { await p.reload(); await expect(p.getByTestId('table')).toBeVisible(); const own = await p.getByTestId(`seat-cards-${i}`).locator('[data-card]').evaluateAll((e) => e.map((x) => (x as HTMLElement).dataset.card)); expect.soft(own, '새로고침 뒤 같은 손패').toEqual(t.seats[0].state.seats[0].cards); expect.soft(await num(p, 'pot')).toBe(75); }
      await p.context().close();
    }
  }
  console.log('무늬 색', JSON.stringify(Object.fromEntries(Object.entries(colors).map(([k, v]) => [k, [...v]])))); expect.soft(new Set(Object.values(colors).flatMap((v) => [...v])).size, '무늬마다 색이 다름').toBe(4);
});

test('첫 화면과 초대 링크', async ({ browser }, info) => {
  const c = await browser.newContext(info.project.name === 'chromium' ? { permissions: ['clipboard-read', 'clipboard-write'] } : {}); const p = await c.newPage(); await p.goto('/'); const nick = p.getByTestId('nickname-input');
  await nick.fill(''); await nick.pressSequentially('😀'.repeat(10)); const got = [...(await nick.inputValue())].length; console.log('이모지 10자 입력 → 들어간 글자', got); expect.soft(got, '이모지 10자가 모두 입력됨').toBe(10);
  await nick.fill(''); await nick.pressSequentially('가나다라마바사아자차카'); console.log('한글 11자 입력 →', await nick.inputValue()); await nick.fill('   '); await p.getByTestId('home-submit').click(); await p.waitForTimeout(400); console.log('빈칸 이름 →', (await p.getByTestId('home-error').count()) ? await p.getByTestId('home-error').innerText() : '오류 글 없음', p.url().replace(base, ''));
  await p.getByTestId('tab-join').click(); await nick.fill('손님'); await p.getByTestId('code-input').fill('ZZZZZZ'); await p.getByTestId('home-submit').click(); await expect.soft(p.getByTestId('home-error')).toHaveText('없는 방입니다.');
  await p.getByTestId('tab-new').click(); await nick.fill('방장'); await p.getByTestId('home-submit').click(); await expect(p.getByTestId('lobby')).toBeVisible(); const token = p.url().split('#')[1]; expect(token).toMatch(/^[0-9a-f]{32}$/);
  const shown = await p.getByTestId('invite-url').evaluate((e) => (e as HTMLInputElement).value ?? e.textContent); const code = await p.getByTestId('room-code').innerText(); expect.soft(shown).toBe(`${base}/t/${code.trim()}`); expect.soft((await p.content()).includes(token), '대기실 HTML에 토큰이 없음').toBe(false);
  await p.getByTestId('copy-invite').click(); await expect(p.getByTestId('copy-result')).toBeVisible(); console.log('복사 결과:', await p.getByTestId('copy-result').innerText()); if (info.project.name === 'chromium') expect.soft(await p.evaluate(() => navigator.clipboard.readText()), '복사한 주소').toBe(shown);
  const q = await (await browser.newContext()).newPage(); await q.goto(shown!); await q.getByTestId('nickname-input').fill('방장'); await q.getByTestId('home-submit').click(); await expect.soft(q.getByTestId('home-error')).toHaveText('같은 방에 이미 있는 닉네임입니다.');
  await expect.soft(p.getByTestId('start-button'), '1명이면 시작할 수 없음').toBeDisabled().catch(() => {}); await p.getByTestId('add-bot-2').click(); await p.getByTestId('start-button').click(); await expect(p.getByTestId('table')).toBeVisible(); await q.getByTestId('nickname-input').fill('늦음'); await q.getByTestId('home-submit').click(); await expect.soft(q.getByTestId('home-error')).toHaveText('이미 시작한 방입니다.');
  await q.goto(`/t/${code.trim()}#${'0'.repeat(32)}`); await expect.soft(q.getByTestId('fatal-error')).toBeVisible(); await c.close(); await q.context().close();
});

test('마지막 사람이 탈락한 핸드의 결과를 보여 주는 시간', async ({ page }) => {
  test.setTimeout(480_000); // 봇이 폴드하거나 사람이 이기면 판이 길어진다. 60초짜리 여섯 판을 모두 돌 수 있게 한다.
  const s = srv(); let shown = false;
  for (let round = 0; round < 6 && !shown; round++) {
    const a = (await s.create('나', { quick: true })).json; const me = new Seat(base, a.code, a.token); await me.open(); await me.until((x: any) => x.state?.hand); await attach(page, me); await page.goto(`/t/${a.code}#${a.token}`); await expect(page.getByTestId('table')).toBeVisible();
    let turn = ''; const log: [number, string, string | null, boolean, number][] = []; let gone = 0; const end = Date.now() + 60000;
    while (Date.now() < end) {
      const h = me.state.hand, k = `${h.number}:${h.turn}`; if (h.legal && turn !== k) { turn = k; const r = h.legal.bet ?? h.legal.raiseTo; r ? me.act(h.legal.bet ? 'bet' : 'raise', r.max) : me.act(h.legal.callTo !== null ? 'call' : 'check'); }
      const v = await page.evaluate(() => { const g = (i: string) => document.querySelector<HTMLElement>(`[data-testid="${i}"]`); return [g('table')?.dataset.hand ?? '', g('seat-status-1')?.textContent ?? null, !!document.querySelector('[data-testid^="seat-won-"]'), document.querySelectorAll('[data-testid^="board-card-"][data-card]').length] as const; });
      log.push([Date.now(), ...v] as never); if (v[1]?.includes('위') || v[1]?.includes('탈락')) gone ||= Date.now(); if (gone && Date.now() - gone > 6000) break; if (me.state.finished && !gone) break; await page.waitForTimeout(40);
    }
    if (gone) { shown = true; const hand = log.find((l) => l[0] >= gone)![1]; const rows = log.filter((l) => l[1] === hand && l[3]); console.log(`탈락한 핸드 ${hand}: 순위가 보인 뒤 같은 핸드의 승자 표시가 ${rows.at(-1)![0] - rows[0][0]}ms 동안 보임`); await expect(page.getByTestId('finished')).toBeVisible({ timeout: 60000 }); console.log('끝 화면:', (await page.getByTestId('finished').innerText()).replace(/\n/g, ' ')); expect.soft(rows.at(-1)![0] - rows[0][0]).toBeGreaterThanOrEqual(3000); }
    me.close();
  }
  expect(shown, '사람이 탈락한 판이 있음').toBe(true);
});
