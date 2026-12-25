import { expect, test, type Page } from '@playwright/test';
// @ts-expect-error 형 정보가 없는 도구
import { Server, Seat, table } from '../api/client.mjs';
import { attach } from './attach';

// 결함을 고친 뒤의 재확인: 닉네임(화면과 서버)과 결과를 보여 주는 시간.
// 시간은 기본 설정(핸드 사이 4,000ms, 봇 지연 1~2초)의 서버에서 잰다.
const base = process.env.E2E_BASE_URL ?? 'http://localhost:5173';
const srv = () => new Server(base);

/** [이름, 값, 받아야 하는지]. 기대값은 문서의 규칙(코드 포인트 1~10자, 보이는 글자가 하나 이상)으로 정했다. */
const smile = '\u{1F600}';
const family = '\u{1F468}\u200D\u{1F469}\u200D\u{1F467}'; // 코드 포인트 5개
const hidden = ['200B', '00A0', '200C', '200D', '200E', '2060', '2063', 'FEFF', '00AD', '061C', '180E', '202E', '2003', '202F', '3000', '3164', '115F', '1160', 'FFA0', '2800', 'FE0F', '034F', '0301', '17B4', 'E0020', 'E0100', '1D173'];
const NAMES: [string, string, boolean][] = [
  ['이모지 10', smile.repeat(10), true],
  ['이모지 11', smile.repeat(11), false],
  ['한글 10', '가'.repeat(10), true],
  ['한글 11', '가'.repeat(11), false],
  ['영문 1', 'a', true],
  ['가족 이모지 1(5자)', family, true],
  ['가족 이모지 2(10자)', family.repeat(2), true],
  ['가족 이모지 2와 글자(11자)', family.repeat(2) + 'a', false],
  ['피부색 이모지', '\u{1F44D}\u{1F3FD}', true],
  ['국기', '\u{1F1F0}\u{1F1F7}', true],
  ['하트와 FE0F', '\u2764\uFE0F', true],
  ['보이는 글자와 200B', 'a\u200B', true],
  ...hidden.map((c): [string, string, boolean] => [`U+${c}`, String.fromCodePoint(parseInt(c, 16)), false]),
  ['200B 두 개', '\u200B\u200B', false],
  ['200B 00A0 3164', '\u200B\u00A0\u3164', false],
  ['200D FE0F 2800', '\u200D\uFE0F\u2800', false],
  ['빈칸 200B 빈칸', ' \u200B ', false],
  ['00A0 열 개', '\u00A0'.repeat(10), false],
];

test('닉네임: 서버', async () => {
  const wrong: string[] = [];
  for (const [name, value, ok] of NAMES) {
    const r = await srv().create(value);
    const good = ok ? r.status === 200 : r.status === 400 && r.json?.error === 'INVALID_NICKNAME';
    if (!good) wrong.push(`${name}: ${r.status} ${r.json?.error ?? ''}`);
  }
  console.log(`서버 닉네임 ${NAMES.length}가지, 다른 것 ${wrong.length}`, wrong.join(' / '));
  expect(wrong).toEqual([]);
});

test('닉네임: 화면', async ({ browser, page }, info) => {
  const wrong: string[] = [];
  const len = (s: string) => [...s].length;
  const nick = page.getByTestId('nickname-input');
  for (const [name, value] of [['이모지', smile], ['한글', '가']]) {
    await page.goto('/');
    await nick.pressSequentially(value.repeat(10));
    const ten = len(await nick.inputValue());
    await nick.pressSequentially(value);
    const eleven = len(await nick.inputValue());
    console.log(`${info.project.name} ${name}: 10번 입력 → ${ten}자, 한 번 더 → ${eleven}자`);
    if (ten !== 10 || eleven !== 10) wrong.push(name);
  }
  for (const [name, value, ok] of NAMES) {
    if (len(value) > 10) {
      await page.goto('/');
      await nick.fill(value);
      const n = len(await nick.inputValue());
      if (n !== 10) wrong.push(`${name}: 칸에 ${n}자`);
      continue;
    }
    const p = await browser.newPage();
    await p.goto(base);
    await p.getByTestId('nickname-input').fill(value);
    await p.getByTestId('home-submit').click();
    const seen = await Promise.race([
      p.getByTestId('lobby').waitFor({ timeout: 8000 }).then(() => 'lobby', () => 'none'),
      p.getByTestId('home-error').waitFor({ timeout: 8000 }).then(() => 'error', () => 'none'),
    ]);
    if (seen !== (ok ? 'lobby' : 'error')) wrong.push(`${name}: ${seen}`);
    else if (ok && !(await p.getByTestId('lobby').innerText()).includes(value)) wrong.push(`${name}: 대기실 이름이 다름`);
    await p.close();
  }
  console.log(`${info.project.name} 화면 닉네임, 다른 것 ${wrong.length}`, wrong.join(' / '));
  expect(wrong).toEqual([]);
});

type Row = [number, string, boolean, number, boolean];
/** 화면이 그려질 때마다 핸드 번호, 승자 표시, 보드의 장수, 끝 화면을 보고 바뀌면 적는다. */
const watch = (page: Page) =>
  page.evaluate(() => {
    const w = window as any;
    w.__log = [];
    const tick = () => {
      const t = document.querySelector<HTMLElement>('[data-testid="table"]');
      const row = [
        t?.dataset.hand ?? '',
        document.querySelectorAll('[data-testid^="seat-won-"]').length > 0,
        document.querySelectorAll('[data-testid^="board-card-"][data-card]').length,
        !!document.querySelector('[data-testid="finished"]'),
      ];
      const k = JSON.stringify(row);
      if (w.__last !== k) {
        w.__last = k;
        w.__log.push([performance.now(), ...row]);
      }
      requestAnimationFrame(tick);
    };
    tick();
  });
const log = (page: Page) =>
  page.evaluate(() => [...(window as any).__log, [performance.now(), '끝', false, 0, false]]) as Promise<Row[]>;

/** 그 핸드의 승자 표시가 보인 시간. 표시가 보인 뒤에 보드가 더 깔렸으면 보드가 다 깔린 때부터 잰다. */
function shownFor(rows: Row[], hand: number) {
  const own = rows.map((r, i) => ({ r, i })).filter(({ r }) => r[1] === String(hand) && r[2]);
  if (!own.length) return -1;
  const full = Math.max(...own.map(({ r }) => r[3]));
  const first = own.find(({ r }) => r[3] === full)!;
  return Math.round(rows[own.at(-1)!.i + 1][0] - first.r[0]);
}

const step = async (t: any, action: string, amount?: number) => {
  const h = t.seats[0].state.hand, s = t.seats[h.toAct - 1];
  const r = await s.tryAct({ type: 'act', hand: h.number, turn: h.turn, action, ...(amount ? { amount } : {}) });
  if (r) throw new Error(`${action} ${r}`);
  for (const q of t.seats) await q.until((x: any) => x.state.hand.number > h.number || x.state.hand.turn > h.turn || x.state.hand.over);
};
const openTable = async (page: Page, code: string, token: string, seat: any) => {
  await attach(page, seat);
  await page.goto(`/t/${code}#${token}`);
  await expect(page.getByTestId('table')).toBeVisible();
  await watch(page);
};

const scenes: [string, [string, number?][]][] = [
  ['모두 폴드', [['fold'], ['fold']]],
  ['플랍 올인', [['call'], ['call'], ['check'], ['bet', 2950], ['call'], ['fold']]],
  ['프리플랍 올인', [['raise', 3000], ['call'], ['fold']]],
];
for (const [name, acts] of scenes)
  for (const round of [1, 2])
    test(`결과 시간: ${name} ${round}`, async ({ page }, info) => {
      const t = await table(srv(), 3);
      await openTable(page, t.code, t.seats[0].token, t.seats[0]);
      for (const [a, n] of acts) await step(t, a, n);
      await expect(page.getByTestId('table')).toHaveAttribute('data-hand', '2', { timeout: 20000 });
      const ms = shownFor(await log(page), 1);
      console.log(`${info.project.name} ${name}: 승자 표시 ${ms}ms`);
      expect(ms).toBeGreaterThanOrEqual(3000);
    });

for (const round of [1, 2])
  test(`결과 시간: 마지막 사람의 탈락 ${round}`, async ({ page }, info) => {
    test.setTimeout(900_000); // 사람이 늘 올인해도 계속 이기면 탈락할 때까지 여러 판이 걸린다.
    for (let k = 0; k < 8; k++) {
      const a = (await srv().create('나', { quick: true })).json;
      const me = new Seat(base, a.code, a.token);
      await me.open();
      await me.until((x: any) => x.state?.hand);
      await openTable(page, a.code, a.token, me);
      let turn = '', out = 0;
      const end = Date.now() + 90000;
      while (Date.now() < end && !out && !me.state.finished) {
        const h = me.state.hand;
        if (me.state.seats[0].stack === 0 && h.over) out = h.number;
        else if (h.legal && turn !== `${h.number}:${h.turn}`) {
          turn = `${h.number}:${h.turn}`;
          const r = h.legal.bet ?? h.legal.raiseTo;
          if (r) me.act(h.legal.bet ? 'bet' : 'raise', r.max);
          else me.act(h.legal.callTo !== null ? 'call' : 'check');
        }
        await page.waitForTimeout(20);
      }
      if (!out || me.state.finished) { me.close(); continue; }
      await page.waitForTimeout(9000);
      const ms = shownFor(await log(page), out);
      console.log(`${info.project.name} 마지막 사람의 탈락(핸드 ${out}): 승자 표시 ${ms}ms`);
      me.close();
      expect(ms).toBeGreaterThanOrEqual(3000);
      return;
    }
    throw new Error('사람이 먼저 탈락한 판이 없음');
  });

test('결과 시간: 토너먼트의 마지막 핸드', async ({ page }, info) => {
  const t = await table(srv(), 2);
  await openTable(page, t.code, t.seats[0].token, t.seats[0]);
  while (!t.seats[0].state.finished) {
    const h = t.seats[0].state.hand;
    const l = h.over ? null : t.seats[h.toAct - 1].state.hand.legal;
    if (!l) { await page.waitForTimeout(30); continue; }
    const r = l.bet ?? l.raiseTo;
    if (r) await step(t, l.bet ? 'bet' : 'raise', r.max);
    else await step(t, l.callTo !== null ? 'call' : 'check');
  }
  const last = t.seats[0].state.hand.number;
  await expect(page.getByTestId('finished')).toBeVisible({ timeout: 20000 });
  await page.waitForTimeout(3500);
  const rows = await log(page);
  const won = rows.find((r) => r[1] === String(last) && r[2])![0], fin = rows.find((r) => r[4])![0];
  const ms = shownFor(rows, last);
  console.log(`${info.project.name} 마지막 핸드 ${last}: 승자 표시 ${ms}ms 넘게 남음, 승자 표시 뒤 ${Math.round(fin - won)}ms에 끝 화면`);
  if (info.project.name === 'chromium') await page.screenshot({ path: `${process.env.E2E_OUT}-final.png` });
  expect(ms).toBeGreaterThanOrEqual(3000);
});
