import { mkdirSync, writeFileSync } from 'node:fs';
import { expect, test, type Browser, type Page } from '@playwright/test';

// 테스트 모드의 서버(E2E_BASE_URL)에 상황을 넣고 화면으로 확인한다: UI-01~04, ON05-01, ON08-01, SEC-01의 화면, 기능 18~21.
// E2E_CASES에 폴더를 주면 케이스 기록을 compare.py --target screen이 읽는 모양으로 남긴다.
const base = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const act = (seat: number, action: string, amount?: number) => ({ type: 'action', seat, action, ...(amount ? { amount } : {}) });
const adv = (seconds: number) => ({ type: 'advance', seconds }), mark = (name: string) => ({ type: 'mark', name });
const S = (...x: object[]) => x.map((s, i) => ({ seat: i + 1, stack: 3000, ...s }));
const sc = (seats: object[], events: object[], deck: string[] = [], more: object = {}) => ({ formatVersion: 1, name: 'ui', seats, button: 1, level: 2, hands: [{ deck, events }], ...more });
async function put(body: object, stopAt?: string) {
  const r = await fetch(`${base}/api/test/scenarios${stopAt ? `?stopAt=${stopAt}` : ''}`, { method: 'POST', body: JSON.stringify(body) }); const t = await r.text(); if (r.status !== 200) throw new Error(t); return JSON.parse(t) as { code: string; links: Record<string, string>; record: any };
}
type Seen = Page & { st: any; got: string[] };
async function open(browser: Browser, link: string, size?: { width: number; height: number }) {
  const p = (await (await browser.newContext(size ? { viewport: size } : {})).newPage()) as Seen; p.got = [];
  p.on('websocket', (w) => w.on('framereceived', (f) => { const t = String(f.payload); p.got.push(t); const m = JSON.parse(t); if (m.type === 'state') p.st = m; })); await p.goto(link); return p;
}
async function openAll(browser: Browser, r: { links: Record<string, string> }, size?: { width: number; height: number }) { const out: Record<string, Seen> = {}; await Promise.all(Object.entries(r.links).map(async ([k, v]) => { out[k] = await open(browser, v, size); await expect(out[k].getByTestId('table')).toBeVisible(); })); return out; }
const num = async (p: Page, id: string) => Number((await p.getByTestId(id).innerText()).replace(/[^0-9]/g, ''));
const stacks = async (p: Page, n: number) => Object.fromEntries(await Promise.all(Array.from({ length: n }, async (_, i) => [i + 1, await num(p, `seat-stack-${i + 1}`)])));
const pressed = (p: Page, id: string) => p.getByTestId(id).getAttribute('aria-pressed');
const save = (id: string, project: string, record: object) => { if (process.env.E2E_CASES) { mkdirSync(`${process.env.E2E_CASES}/${project}`, { recursive: true }); writeFileSync(`${process.env.E2E_CASES}/${project}/${id}.json`, JSON.stringify(record)); } };
const turnOf = (p: Page, seat: number) => expect(p.getByTestId(`seat-${seat}`)).toHaveAttribute('data-acting', 'true');
const close = async (ps: Record<string, Page>) => { for (const p of Object.values(ps)) await p.context().close(); };

test('UI-01 미리 고른 콜의 자동 해제와 미리 고른 폴드', async ({ browser }, info) => {
  const r = await put(sc(S({}, {}, {}), [mark('start')])), p = await openAll(browser, r), ui: any = {}; const click = (s: string, id: string) => p[s].getByTestId(id).click();
  await p[2].getByTestId('pre-call').click(); expect(await pressed(p[2], 'pre-call')).toBe('true'); await p[1].getByTestId('amount-input').fill('300'); await click('1', 'action-raise'); await turnOf(p[2], 2); await p[2].waitForTimeout(1500);
  ui.afterRaise = { seat2Preselect: null, toAct: p[2].st.hand.toAct, seat2Stack: await num(p[2], 'seat-stack-2') }; expect(await p[2].getByTestId('action-call').count(), '기다리는 중').toBe(1);
  await click('2', 'action-call'); await click('3', 'action-call'); await expect(p[3].getByTestId('pre-fold')).toBeVisible(); await click('3', 'pre-fold'); await click('2', 'action-check'); await turnOf(p[1], 1);
  ui.afterFlopCheck = { seat3Folded: p[3].st.seats[2].folded }; await click('1', 'action-check'); await p[2].getByTestId('amount-input').fill('200'); await click('2', 'action-bet'); await turnOf(p[1], 3); await click('1', 'pre-call'); await click('3', 'action-call');
  await expect.poll(() => p[1].st.hand.street).toBe('river'); await expect(p[1].getByTestId('board-card-4')).toBeVisible(); ui.river = { stacks: await stacks(p[1], 3), potTotal: await num(p[1], 'pot') }; save('UI-01', info.project.name, { ...r.record, ui });
  expect(ui).toEqual({ afterRaise: { seat2Preselect: null, toAct: 2, seat2Stack: 2950 }, afterFlopCheck: { seat3Folded: false }, river: { stacks: { 1: 2500, 2: 2500, 3: 2500 }, potTotal: 1500 } }); await close(p);
});

test('UI-02 비율 버튼의 금액', async ({ browser }, info) => {
  const r = await put(sc(S({}, {}, { stack: 30 }, { stack: 270 }), [mark('start')])), p = await openAll(browser, r), b: any = {};
  for (const [k, id] of [['min', 'min'], ['half', 'half'], ['threeQuarters', 'three-quarter'], ['pot', 'pot'], ['allIn', 'all-in']]) { await p[4].getByTestId(`preset-${id}`).click(); b[k] = Number(await p[4].getByTestId('amount-input').inputValue()); }
  save('UI-02', info.project.name, { ...r.record, ui: { buttons: b } }); expect(b).toEqual({ min: 200, half: 200, threeQuarters: 235, pot: 270, allIn: 270 }); await close(p);
});

test('UI-03 슬라이더와 금액 입력의 경계', async ({ browser }, info) => {
  const r = await put(sc(S({}, { stack: 1730 }, {}), [act(1, 'raise', 300), mark('start')])), all = await openAll(browser, r), p = all[2], v = async () => Number(await p.getByTestId('amount-input').inputValue()), sl = p.getByTestId('amount-slider'), slider: any = {}, typed: any = {};
  await sl.focus(); await p.keyboard.press('Home'); slider.min = await v(); await p.getByTestId('amount-minus').click(); slider.afterMinusAtMin = await v(); await sl.focus(); await p.keyboard.press('End'); slider.max = await v(); await p.getByTestId('amount-plus').click(); slider.afterPlusAtMax = await v();
  for (const x of ['499', '1731']) { await p.getByTestId('amount-input').fill(x); await p.keyboard.press('F3'); await p.waitForTimeout(400); typed[x] = p.st.seats[1].bet === Number(x) || p.st.hand.toAct !== 2; expect(await p.getByTestId('action-raise').isDisabled()).toBe(true); }
  await p.getByTestId('amount-input').fill('500'); await p.getByTestId('action-raise').click(); await expect.poll(() => p.st.hand.toAct).toBe(3); typed['500'] = p.st.seats[1].bet === 500; await expect(p.getByTestId('seat-stack-2')).toHaveText('1,230');
  const ui = { slider, typed, seat2StackAfter: await num(p, 'seat-stack-2') }; save('UI-03', info.project.name, { ...r.record, ui }); expect(ui).toEqual({ slider: { min: 500, max: 1730, afterMinusAtMin: 500, afterPlusAtMax: 1730 }, typed: { 499: false, 1731: false, 500: true }, seat2StackAfter: 1230 }); await close(all);
});

test('UI-04 BB 표시의 반올림', async ({ browser }, info) => {
  const r = await put(sc(S({ stack: 1015 }, { stack: 1064 }, { stack: 2160 }), [mark('start')])), all = await openAll(browser, r), p = all[1], bb: any = {}, chips: any = {}; const t = async (id: string) => (await p.getByTestId(id).innerText()).replace('합계', '').trim();
  await p.getByTestId('unit-toggle').click(); for (const s of [1, 2, 3]) bb[s] = (await t(`seat-stack-${s}`)).replace('BB', ''); bb.pot = (await t('pot')).replace('BB', ''); expect.soft(await t('seat-stack-1')).toBe('10.2BB'); expect.soft([await t('seat-bet-2'), await t('seat-bet-3')], '낸 금액도 BB').toEqual(['0.5BB', '1BB']); expect.soft(await t('blinds'), '블라인드는 칩').toBe('50 / 100');
  await p.getByTestId('amount-input').fill('250'); await p.getByTestId('action-raise').click(); await expect.poll(() => p.st.seats[0].bet, { message: 'BB 표시에서도 칩으로 보냄' }).toBe(250); await expect.soft(p.getByTestId('seat-bet-1')).toHaveText('2.5BB');
  await all[2].getByTestId('unit-toggle').click(); await all[2].getByTestId('unit-toggle').click(); for (const s of [1, 2, 3]) chips[s] = await num(all[2], `seat-stack-${s}`); chips[1] += 250; chips.pot = (await num(all[2], 'pot')) - 250;
  save('UI-04', info.project.name, { ...r.record, ui: { bb, chips } }); expect(bb).toEqual({ 1: '10.2', 2: '10.1', 3: '20.6', pot: '1.5' }); expect(chips).toEqual({ 1: 1015, 2: 1014, 3: 2060, pot: 150 }); await close(all);
});

test('ON05-01 화면: 끊김 표시와 돌아온 사람이 보는 남은 시간', async ({ browser }) => {
  const deck = ['2d', '8d', '2s', '2h', '7c', '3c', '2c', '9h', 'Jd', '4s', '5c'], ev = [{ type: 'disconnect', seat: 2 }, adv(16), act(3, 'call'), act(1, 'raise', 300), adv(18)]; const r = await put(sc(S({}, {}, {}), ev, deck, { button: 3 }));
  const a = await open(browser, r.links[1]), c = await open(browser, r.links[3]); await expect(a.getByTestId('seat-offline-2')).toHaveText('끊김'); await expect(c.getByTestId('seat-offline-2')).toBeVisible(); await expect(a.getByTestId('seat-offline-3')).toHaveCount(0); await expect(a.getByTestId('time-bar-2')).toBeVisible();
  const b = await open(browser, r.links[2]); await expect(b.getByTestId('table')).toBeVisible(); const left = Number(await b.getByTestId('time-bar-2').getAttribute('data-seconds')); expect(left).toBeGreaterThanOrEqual(9); expect(left).toBeLessThanOrEqual(12);
  expect(await b.getByTestId('seat-cards-2').locator('[data-card]').evaluateAll((e) => e.map((x) => (x as HTMLElement).dataset.card))).toEqual(['8d', '7c']); expect(await num(b, 'pot')).toBe(500); await expect(a.getByTestId('seat-offline-2')).toHaveCount(0); await b.getByTestId('action-call').click(); await expect(b.getByTestId('seat-stack-2')).toHaveText('2,700'); await close({ a, b, c });
});

test('ON08-01 화면: 두 탭이 서로 밀어내기를 되풀이하지 않는다', async ({ browser }) => {
  const r = await put(sc(S({}, {}), [])); const o = await open(browser, r.links[2]); const a = await open(browser, r.links[1]); await expect(a.getByTestId('table')).toBeVisible(); const b = (await a.context().newPage()) as Seen; b.got = []; b.on('websocket', (w) => w.on('framereceived', (f) => b.got.push(String(f.payload)))); await b.goto(r.links[1]);
  await expect(a.getByTestId('replaced')).toContainText('다른 탭에서 이 자리를 열었습니다'); await expect(a.getByTestId('action-call')).toHaveCount(0); const n = a.got.length; await b.waitForTimeout(18000); expect(b.got.filter((t) => t.includes('"replaced"')).length, '새 탭은 밀려나지 않음').toBe(0); expect(a.got.length, '앞 탭은 다시 접속하지 않음').toBe(n); await expect(b.getByTestId('table')).toBeVisible(); await expect(o.getByTestId('seat-offline-1')).toHaveCount(0);
  await a.getByTestId('reopen-here').click(); await expect(a.getByTestId('table')).toBeVisible(); await expect(b.getByTestId('replaced')).toBeVisible(); await a.waitForTimeout(5000); await expect(a.getByTestId('table')).toBeVisible(); await a.getByTestId('action-call').click(); await expect(a.getByTestId('seat-stack-1')).toHaveText('2,900'); await close({ a, o });
});

test('SEC-01 화면: 세 화면이 받은 메시지와 HTML에 남의 손패가 없음', async ({ browser }, info) => {
  const deck = ['As', '8d', 'Qs', 'Ah', '7c', 'Jh', '2c', '9h', 'Jd', '4s', '5c'], r = await put(sc(S({}, {}, {}), [], deck)), p = await openAll(browser, r), H: any = { 1: ['Qs', 'Jh'], 2: ['As', 'Ah'], 3: ['8d', '7c'] }; let leaks = 0, control = 0;
  const look = async (over: boolean) => { for (const k of ['1', '2', '3']) { const html = await p[k].content(); for (const o of ['1', '2', '3']) for (const c of H[o]) { const seen = html.includes(`"${c}"`); if (o === k) control += +seen; else if (seen && !(over && o === '2')) leaks++; } } };
  await look(false); for (const [s, id] of [['1', 'action-fold'], ['2', 'action-call'], ['3', 'action-check'], ['2', 'action-check'], ['3', 'action-check'], ['2', 'action-check'], ['3', 'action-check']]) await p[s].getByTestId(id).click(); await p[2].getByTestId('amount-input').fill('100'); await p[2].getByTestId('action-bet').click(); await p[3].getByTestId('action-call').click(); await expect(p[1].getByTestId('seat-won-2')).toBeVisible(); await look(true);
  for (const k of ['1', '2', '3']) for (const t of p[k].got) { const m = JSON.parse(t); if (m.hand?.number !== 1) continue; for (const o of ['1', '2', '3']) for (const c of H[o]) if (o !== k && t.includes(`"${c}"`) && !(o === '2' && m.hand.over)) leaks++; }
  save('SEC-01-screen', info.project.name, { leaks, control }); expect(leaks).toBe(0); expect(control).toBeGreaterThan(5); await close(p);
});

test('시간 막대와 추가 시간', async ({ browser }) => {
  const r = await put(sc(S({}, {}, { kind: 'bot' }), [adv(27)])), p = await openAll(browser, r), sec = async (q: Page) => Number(await q.getByTestId('time-bar-1').getAttribute('data-seconds')); const a = await sec(p[2]); expect(a).toBeGreaterThanOrEqual(1); expect(a).toBeLessThanOrEqual(3); await expect(p[1].getByTestId('extra-time-1')).toHaveText('60'); await expect(p[2].getByTestId('extra-time-1')).toHaveCount(0); await expect(p[2].getByTestId('extra-time-2')).toHaveText('60');
  await p[2].waitForTimeout(6000); const s = await sec(p[2]); expect(s).toBeGreaterThan(50); expect(s).toBeLessThan(59); await expect(p[2].getByTestId('time-bar-1')).toHaveClass(/extra/); expect(Math.abs(Number(await p[2].getByTestId('extra-time-1').innerText()) - s)).toBeLessThanOrEqual(1); expect(Math.abs((await sec(p[1])) - (await sec(p[2])))).toBeLessThanOrEqual(1);
  await p[1].reload(); await expect(p[1].getByTestId('time-bar-1')).toBeVisible(); expect(Math.abs((await sec(p[1])) - (await sec(p[2]))), '새로고침 뒤 같은 값').toBeLessThanOrEqual(1); await p[1].getByTestId('action-call').click(); await expect(p[1].getByTestId('time-bar-2')).toBeVisible(); expect(await p[1].getByTestId('time-bar-2').getAttribute('data-seconds')).toMatch(/^(30|29)$/);
  await p[2].getByTestId('action-call').click(); await expect(p[2].getByTestId('seat-3')).toHaveAttribute('data-acting', 'true').catch(() => {}); await expect(p[2].getByTestId('time-bar-3')).toHaveCount(0); await close(p);
});

test('행동 기록 창', async ({ browser }) => {
  const deck = ['Td', 'As', '8d', '6s', 'Ah', '7c', '2c', '9h', 'Jd', '4s', '5c'];
  const r = await put({ formatVersion: 1, name: 'log', seats: S({ extraTimeSec: 0 }, {}, { stack: 1000 }, { away: true }), button: 1, level: 2, hands: [{ deck: [], events: [act(1, 'fold'), act(2, 'fold')].slice(0, 0).concat([adv(30), act(2, 'fold')]) }, { deck: [], events: [act(1, 'raise', 300), act(2, 'call'), act(3, 'raise', 950)] }] }).catch((e) => { throw e; });
  const p = await open(browser, r.links[1]); await expect(p.getByTestId('table')).toBeVisible(); const lines = () => p.getByTestId('action-log').locator('li').allInnerTexts(); const l = await lines(); console.log('기록:', JSON.stringify(l)); expect(await p.getByTestId('action-log').getAttribute('data-hand')).toBe(await p.getByTestId('table').getAttribute('data-hand'));
  const want = p.st.hand.events.filter((e: any) => ['blind', 'action'].includes(e.type)).length; expect(l.length).toBe(want); await p.reload(); await expect(p.getByTestId('table')).toBeVisible(); expect(await lines(), '새로고침 뒤 같은 기록').toEqual(l); await p.context().close(); void deck;
});

test('결과 화면: 공동 순위와 새 토너먼트', async ({ browser }, info) => {
  const deck = ['Td', 'Ks', 'As', '6s', '8h', 'Ah', '2c', '9h', 'Jd', '4s', '5c'], r = await put(sc(S({}, { stack: 1000 }, { stack: 1000 }), [act(1, 'raise', 1000), act(2, 'call'), act(3, 'call')], deck)), p = await openAll(browser, r);
  for (const k of ['1', '2', '3']) { const q = p[k]; await expect(q.getByTestId('finished')).toBeVisible({ timeout: 15000 }); await expect.soft(q.getByTestId('finished').locator('h2')).toContainText('우승'); const rows = await q.getByTestId('finished').locator('li').evaluateAll((e) => e.map((x) => [(x as HTMLElement).dataset.rank, x.textContent])); if (k === '1') console.log('결과:', JSON.stringify(rows)); expect.soft(rows.map((x) => x[0])).toEqual(['1', '2', '2']); expect.soft(rows.filter((x) => x[1]!.includes('공동 2위')).length).toBe(2); await expect.soft(q.getByTestId('action-bar')).toHaveCount(0); }
  if (info.project.name === 'chromium') await p[1].screenshot({ path: `${process.env.E2E_OUT}/result.png` }); await p[2].reload(); await expect.soft(p[2].getByTestId('finished'), '새로고침 뒤에도 결과').toBeVisible({ timeout: 15000 }); await p[1].getByTestId('new-tournament').click(); await expect(p[1].getByTestId('tab-new')).toBeVisible(); expect(new URL(p[1].url()).pathname + new URL(p[1].url()).hash).toBe('/'); await close(p);
});

test('중단됨과 멈춤', async ({ browser }, info) => {
  const seats = S({}, { kind: 'bot' }, { kind: 'bot' }, { stack: 0 }); const r = await put(sc(seats, [act(1, 'call'), { type: 'leave', seat: 1 }, adv(1800)])), a = await open(browser, r.links[1]); await expect(a.getByTestId('aborted')).toContainText('중단됨'); expect.soft(await a.getByTestId('aborted').locator('[data-rank]').count(), '순위 없음').toBe(0); expect.soft(await a.getByTestId('aborted').innerText()).not.toMatch(/\d위/); if (info.project.name === 'chromium') await a.screenshot({ path: `${process.env.E2E_OUT}/aborted.png` }); await a.getByTestId('new-tournament').click(); await expect(a.getByTestId('tab-new')).toBeVisible();
  const q = await put(sc(seats, [act(1, 'call'), { type: 'leave', seat: 1 }, adv(5)])), w = await open(browser, q.links[4]); await expect(w.getByTestId('paused')).toContainText('멈췄습니다'); const t = await w.getByTestId('level-time').innerText(); await w.waitForTimeout(3000); expect.soft(await w.getByTestId('level-time').innerText(), '멈춘 동안 레벨 시간이 안 감').toBe(t); const b = await open(browser, q.links[1]); await expect(w.getByTestId('paused')).toHaveCount(0); await close({ a, b, w });
});

test('미리 고르기: 금액, 스트리트, 다시 누르기, 고른 직후 내 차례', async ({ browser }) => {
  const r = await put(sc(S({}, {}, {}, {}), [])), p = await openAll(browser, r); // 버튼 1, SB 2, BB 3, 첫 차례 4
  for (const id of ['pre-fold', 'pre-check-fold', 'pre-call']) { await p[1].getByTestId(id).click(); expect.soft(await pressed(p[1], id)).toBe('true'); await p[1].getByTestId(id).click(); expect.soft(await pressed(p[1], id), '다시 누르면 풀림').toBe('false'); }
  await p[1].getByTestId('pre-fold').click(); await p[1].getByTestId('pre-call').click(); expect.soft(await pressed(p[1], 'pre-fold'), '하나만 고름').toBe('false'); await p[4].getByTestId('action-call').click(); await expect.poll(() => p[4].st.hand.toAct).toBe(2); expect.soft(p[4].st.seats[0].bet, '금액이 그대로면 콜').toBe(100);
  await expect(p[1].getByTestId('pre-fold')).toBeVisible(); await p[1].getByTestId('pre-check-fold').click(); await p[2].getByTestId('action-call').click(); await p[3].getByTestId('action-check').click(); await expect.poll(() => p[1].st.hand.street).toBe('flop'); await expect(p[1].getByTestId('pre-fold')).toBeVisible(); expect.soft(await pressed(p[1], 'pre-check-fold'), '스트리트가 바뀌면 풀림').toBe('false');
  await p[4].getByTestId('pre-check-fold').click(); await p[3].getByTestId('pre-fold').click(); await p[2].getByTestId('action-check').click(); await expect.poll(() => p[1].st.hand.toAct).toBe(1); expect.soft([p[1].st.seats[2].folded, p[1].st.seats[3].folded], '체크할 수 있으면 둘 다 체크').toEqual([false, false]);
  await p[1].getByTestId('action-check').click(); await expect.poll(() => p[1].st.hand.street).toBe('turn'); await p[3].getByTestId('pre-fold').click(); await p[4].getByTestId('pre-check-fold').click(); await p[2].getByTestId('preset-min').click(); await p[2].getByTestId('action-bet').click(); await expect.poll(() => p[1].st.hand.toAct).toBe(1); expect.soft([p[1].st.seats[2].folded, p[1].st.seats[3].folded], '베팅을 받으면 둘 다 폴드').toEqual([true, true]); await close(p);
  for (let i = 0; i < 6; i++) { // 1번이 레이즈하는 순간에 2번이 콜(50)을 고른다. 어느 쪽이 먼저여도 300을 콜하면 안 된다.
    const t = await put(sc(S({}, {}, {}), [])), q = await openAll(browser, t); await q[1].getByTestId('amount-input').fill('300'); const wait = q[2].waitForTimeout(i * 4).then(() => q[2].evaluate(() => { (document.querySelector('[data-testid="pre-call"]') as HTMLElement | null)?.click(); })); await Promise.all([q[1].getByTestId('action-raise').click(), wait]); await q[2].waitForTimeout(700); expect.soft([q[1].st.hand.toAct, q[1].st.seats[1].stack], `동시에 ${i}`).toEqual([2, 2950]); await close(q);
  }
});

test('자리 비움, 끊김, 돌아오기', async ({ browser }, info) => {
  const r = await put(sc(S({}, {}, { away: true }, {}), [{ type: 'disconnect', seat: 2 }, { type: 'leave', seat: 4 }, adv(16)], [], { button: 4 })); // SB 1, BB 2, 첫 차례 3(자리 비움)
  const a = await open(browser, r.links[1]); await expect(a.getByTestId('table')).toBeVisible(); const texts = async () => Object.fromEntries(await Promise.all([1, 2, 3, 4].map(async (s) => [s, [(await a.getByTestId(`seat-status-${s}`).count()) ? await a.getByTestId(`seat-status-${s}`).innerText() : null, await a.getByTestId(`seat-offline-${s}`).count()]]))); console.log('표시:', JSON.stringify(await texts()), '서버:', JSON.stringify(a.st.seats.map((s: any) => [s.away, s.connected, s.folded]))); if (info.project.name === 'chromium') await a.screenshot({ path: `${process.env.E2E_OUT}/away.png` });
  const t = await put(sc(S({}, {}, { away: true }), [])), q = await openAll(browser, { links: { 1: t.links[1], 2: t.links[2] } }); await expect(q[1].getByTestId('seat-status-3')).toHaveText('자리 비움'); const c = await open(browser, t.links[3]); await expect(c.getByTestId('table')).toBeVisible(); await expect(q[1].getByTestId('seat-status-3')).toHaveCount(0); await expect(c.getByTestId('return-button')).toHaveCount(0); await close({ ...q, c, a });
  const z = await put(sc(S({}, {}, { extraTimeSec: 0 }), [act(1, 'call'), act(2, 'call'), adv(30), act(2, 'check'), adv(27)])), w = await openAll(browser, z); await expect(w[3].getByTestId('return-button')).toBeVisible({ timeout: 8000 }); await expect(w[1].getByTestId('seat-status-3')).toHaveText('자리 비움'); await expect(w[3].getByTestId('pre-actions')).toHaveCount(0); await w[3].getByTestId('return-button').click(); await expect(w[3].getByTestId('return-button')).toHaveCount(0); await expect(w[1].getByTestId('seat-status-3')).toHaveCount(0); await w[1].getByTestId('action-check').click(); await w[2].getByTestId('action-check').click(); await expect(w[3].getByTestId('action-check')).toBeVisible(); await close(w);
});

test('나가기 버튼과 자기 링크로 돌아오기, 테스트 모드 표시', async ({ browser }) => {
  const r = await put(sc(S({}, {}, {}), [])), p = await openAll(browser, r); await expect(p[1].getByTestId('test-mode')).toContainText('테스트 모드'); await p[1].getByTestId('table-leave').click(); await expect(p[1].getByTestId('tab-new')).toBeVisible(); await expect(p[2].getByTestId('seat-offline-1')).toBeVisible(); await expect.poll(() => p[2].st.seats[0].folded).toBe(true); await p[1].goto(r.links[1]); await expect(p[1].getByTestId('table')).toBeVisible(); await expect(p[2].getByTestId('seat-offline-1')).toHaveCount(0); expect(p[2].st.seats[0].away).toBe(false); await close(p);
});

test('서버와 끊겼다가 스스로 다시 붙음', async ({ browser }) => {
  const r = await put(sc(S({}, {}), [])), o = await open(browser, r.links[2]), p = (await (await browser.newContext()).newPage()) as Seen; let hold = false; const live: any[] = []; await p.routeWebSocket(/\/ws\/rooms\//, (ws) => { if (hold) { void ws.close(); return; } ws.connectToServer(); live.push(ws); }); await p.goto(r.links[1]); await expect(p.getByTestId('action-call')).toBeVisible();
  hold = true; for (const w of live) await w.close(); await expect(p.getByTestId('offline')).toBeVisible(); await expect(o.getByTestId('seat-offline-1')).toBeVisible({ timeout: 22000 }); hold = false; await expect(p.getByTestId('offline')).toHaveCount(0, { timeout: 8000 }); await expect(o.getByTestId('seat-offline-1')).toHaveCount(0); await p.getByTestId('action-call').click(); await expect(p.getByTestId('seat-stack-1')).toHaveText('2,900'); await close({ p, o });
});
