import { execFileSync } from 'node:child_process';
import { appendFileSync } from 'node:fs';
import { expect, test, type Browser, type Page } from '@playwright/test';

// full-game.spec.ts와 같은 진행에, 판 중간의 `docker compose down`과 `up`을 더했다. 화면은 새로고침하지 않고 스스로 다시 붙어야 한다.
// QA_REPO에 저장소 폴더를 준다. 볼륨은 지우지 않는다.
// 화면에 보인 값은 서버의 핸드 기록(GET /api/rooms/{code}/hands)과 비교한다.
// E2E_RECORD에 파일을 주면 기록과 자리마다 본 손패를 한 줄 JSON으로 남긴다(verify_records.py가 다시 계산).

const START = 3000;
type Shot = {
  hand: number; turn: number; pot: number; board: string[]; finished: boolean; actionBar: string[]; legalMin: number | null;
  stacks: Record<string, number>; cards: Record<string, string[]>; won: Record<string, number>; bets: Record<string, number>;
};

function snapshot(): Shot | null {
  const get = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`);
  const num = (e: Element | null) => (e ? Number((e.textContent ?? '').replace(/[^0-9]/g, '')) : 0);
  const table = get('table');
  if (!table) return null;
  const out = { stacks: {}, cards: {}, won: {}, bets: {} } as Shot;
  for (let s = 1; s <= 6; s++) {
    const stack = get(`seat-stack-${s}`);
    if (!stack) continue;
    out.stacks[s] = num(stack);
    const cards = get(`seat-cards-${s}`);
    if (cards) out.cards[s] = [...cards.querySelectorAll<HTMLElement>('[data-card]')].map((c) => c.dataset.card ?? '');
    if (get(`seat-won-${s}`)) out.won[s] = num(get(`seat-won-${s}`));
    if (get(`seat-bet-${s}`)) out.bets[s] = num(get(`seat-bet-${s}`));
  }
  const input = get('amount-input');
  return {
    ...out, hand: Number(table.dataset.hand), turn: Number(table.dataset.turn), pot: num(get('pot')), finished: !!get('finished'),
    board: [...document.querySelectorAll<HTMLElement>('[data-testid^="board-card-"]')].map((c) => c.dataset.card ?? '').filter(Boolean),
    actionBar: ['fold', 'check', 'call', 'bet', 'raise'].filter((a) => { const b = get(`action-${a}`) as HTMLButtonElement | null; return b && !b.disabled; }),
    legalMin: input ? Number(input.dataset.min) : null,
  };
}

/** 시드로 정해지는 난수. 실패하면 같은 시드로 다시 돌릴 수 있다(첫 버튼과 카드는 서버의 난수라 같지 않다). */
function random(seed: number) {
  let x = seed >>> 0;
  return () => { x = (Math.imul(x, 1664525) + 1013904223) >>> 0; return x / 2 ** 32; };
}

async function enter(browser: Browser, humans: number, bots: number, tab?: string) {
  const pages: Page[] = [];
  const problems: string[] = [];
  const open = async () => {
    const page = await (await browser.newContext()).newPage();
    // 지금 살아 있는 WebSocket이 상태를 받았는지 본다. 끊기면 거짓이 된다.
    await page.addInitScript(() => { const W = window.WebSocket; window.WebSocket = class extends W { constructor(url: string | URL, p?: string | string[]) { super(url, p); this.addEventListener('message', (e) => { if (String(e.data).includes('"state"')) (window as any).__open = true; }); this.addEventListener('close', () => { (window as any).__open = false; }); } } as typeof WebSocket; });
    page.on('pageerror', (e) => problems.push(`화면 오류: ${e.message}`));
    pages.push(page);
    return page;
  };
  const host = await open();
  await host.goto('/');
  await host.getByTestId(tab ?? 'tab-new').click();
  await host.getByTestId('nickname-input').fill('방장');
  await host.getByTestId('level-select').selectOption('1');
  await host.getByTestId('home-submit').click();
  await expect(host.getByTestId('lobby')).toBeVisible();
  const code = (await host.getByTestId('room-code').innerText()).trim();
  const invite = `/t/${code}`;
  for (let i = 2; i <= humans; i++) {
    const page = await open();
    await page.goto(invite);
    await expect(page.getByTestId('invite-code')).toContainText(code);
    await page.getByTestId('nickname-input').fill(`손님${i}`);
    await page.getByTestId('home-submit').click();
    await expect(page.getByTestId('lobby')).toBeVisible();
    await expect(host.getByTestId(`lobby-name-${i}`)).toContainText(`손님${i}`);
    await expect(page.getByTestId('start-button')).toHaveCount(0);
  }
  for (let i = 0; i < bots; i++) {
    await host.getByTestId(`add-bot-${humans + 1 + i}`).click();
    await expect(host.getByTestId(`lobby-name-${humans + 1 + i}`)).toContainText('봇');
  }
  await host.getByTestId('start-button').click();
  for (const page of pages) await expect(page.getByTestId('table')).toBeVisible();
  return { pages, code, problems };
}

const dc = (...a: string[]) => execFileSync('docker', ['compose', ...a], { cwd: process.env.QA_REPO, stdio: 'ignore' });
const core = (s: Shot | null) => s && JSON.stringify([s.hand, s.turn, s.pot, s.board, s.stacks, s.bets, s.cards, s.actionBar]);

/** 한 번 껐다 켜고, 세 화면이 끄기 전과 같은 상태로 스스로 돌아오는지 본다. */
async function restart(pages: Page[], problems: string[]) {
  const before = (await Promise.all(pages.map((p) => p.evaluate(snapshot)))).map(core);
  dc('down');
  await pages[0].waitForTimeout(3000);
  const banner = await Promise.all(pages.map((p) => p.getByTestId('offline').isVisible()));
  dc('up', '-d', '--wait');
  const up = Date.now();
  let after: (string | null)[] = [];
  let live = false;
  while (Date.now() - up < 60_000 && !live) {
    live = (await Promise.all(pages.map((p) => p.evaluate(() => (window as any).__open === true)))).every(Boolean);
    after = (await Promise.all(pages.map((p) => p.evaluate(snapshot)))).map(core);
    if (!live) await pages[0].waitForTimeout(200);
  }
  await pages[0].waitForTimeout(500);
  after = (await Promise.all(pages.map((p) => p.evaluate(snapshot)))).map(core);
  if (!live) problems.push('다시 켠 뒤 60초 안에 스스로 붙지 않은 화면이 있음');
  before.forEach((b, i) => { if (b !== after[i]) problems.push(`${i + 1}번 화면이 다시 켠 뒤 다름: ${b} → ${after[i]}`); });
  console.log(`껐다 켬: 핸드와 차례 ${before[0]?.slice(0, 8)}, 꺼진 동안 안내가 보인 화면 ${banner.filter(Boolean).length}/3, 켜진 뒤 ${((Date.now() - up - 500) / 1000).toFixed(1)}초에 세 화면이 붙음, 상태 같음 ${before.every((b, i) => b === after[i])}`);
}

async function play(browser: Browser, humans: number, bots: number, seed: number, name: string) {
  const { pages, code, problems } = await enter(browser, humans, bots);
  const rnd = random(seed);
  const total = START * (humans + bots);
  const holes: Record<string, Record<string, string[]>> = {};
  const ends: Record<string, Shot[]> = {};
  const sent = new Map<number, string>();
  let restarted = 0, clicks = 0, checked = 0, lastChange = Date.now(), lastKey = '', mostBets = 0;

  for (;;) {
    const shots = await Promise.all(pages.map((p) => p.evaluate(snapshot)));
    const key = JSON.stringify(shots.map((s) => s && [s.hand, s.turn, s.board, s.pot, s.finished]));
    if (key !== lastKey) { lastKey = key; lastChange = Date.now(); }
    if (Date.now() - lastChange > 20_000) throw new Error(`20초 동안 화면이 그대로임: ${JSON.stringify(shots)}`);
    const at = [3, 5][restarted];
    const now = shots[0];
    if (at && now && now.hand >= at && shots.every((s) => s && s.hand === now.hand && s.turn === now.turn) && shots.some((s) => s!.actionBar.length) && now.bets && clicks % 2) {
      restarted++;
      await restart(pages, problems);
      sent.clear(); lastChange = Date.now();
      continue;
    }
    for (const [i, s] of shots.entries()) {
      if (!s) { problems.push(`${i + 1}번 화면에 테이블이 없음`); continue; }
      checked++;
      const sum = Object.values(s.stacks).reduce((a, b) => a + b, 0) + s.pot;
      // 끝난 핸드는 분배를 보여 주는 중일 수 있어 아래에서 마지막 모습으로 따로 비교한다.
      const awarding = Object.keys(s.won).length > 0 || s.pot === 0;
      if (sum !== total && !awarding) problems.push(`핸드 ${s.hand} 차례 ${s.turn} ${i + 1}번 화면의 칩 합 ${sum}`);
      mostBets = Math.max(mostBets, Object.keys(s.bets).length);
      for (const [seat, cards] of Object.entries(s.cards)) if (cards.length === 2 && cards.every(Boolean)) (holes[s.hand] ??= {})[seat] = cards;
      if (awarding && s.pot === 0) (ends[`${s.hand}:${i}`] ??= []).push(s);
      const step = `${s.hand}:${s.turn}`;
      if (s.actionBar.length && sent.get(i) !== step) {
        sent.set(i, step);
        const page = pages[i], k = rnd(), up = s.actionBar.find((a) => a === 'bet' || a === 'raise');
        const push = s.hand <= 6 ? 0 : Math.min(0.5, s.hand * 0.015); // 처음 여섯 핸드는 스스로 올인하지 않고, 그 뒤로 올인이 늘어 끝나게 한다.
        if (up && k < push) { await page.getByTestId('preset-all-in').click(); await page.getByTestId(`action-${up}`).click(); }
        else if (up && k < push + 0.18) { await page.getByTestId(k < push + 0.09 ? 'preset-min' : 'preset-half').click(); await page.getByTestId(`action-${up}`).click(); }
        else if (s.actionBar.includes('fold') && k > 0.85) await page.getByTestId('action-fold').click();
        else await page.getByTestId(s.actionBar.includes('check') ? 'action-check' : 'action-call').click();
        clicks++;
      }
    }
    if (shots.every((s) => s?.finished)) break;
    await pages[0].waitForTimeout(25);
  }

  for (const page of pages) {
    await expect(page.getByTestId('finished')).toBeVisible();
    if (await page.getByTestId('rejection').count()) problems.push(`거절이 화면에 남음: ${await page.getByTestId('rejection').innerText()}`);
  }
  const request = pages[0].request;
  await expect.poll(async () => { const h = (await (await request.get(`/api/rooms/${code}/hands`)).json()).hands; return Object.values(h.at(-1)?.stacks ?? {}).filter(Boolean).length; }).toBe(1);
  const { hands } = await (await request.get(`/api/rooms/${code}/hands`)).json();
  const actions: Record<string, unknown[]> = {};
  for (const h of hands) actions[h.hand] = (await (await request.get(`/api/rooms/${code}/hands/${h.hand}/actions`)).json()).actions;

  // 끝난 핸드마다 화면의 마지막 모습과 서버 기록을 비교한다.
  const positive = (r: Record<string, number>) => Object.fromEntries(Object.entries(r).filter(([, v]) => v));
  let compared = 0;
  const missing: string[] = [];
  for (const h of hands) for (let i = 0; i < pages.length; i++) {
    const seen = ends[`${h.hand}:${i}`]?.filter((s) => Object.keys(s.won).length) ?? [];
    if (!seen.length) { missing.push(`${h.hand}:${i + 1}`); continue; }
    const s = seen.at(-1)!;
    compared++;
    // 탈락한 자리는 기록에 없을 수 있으므로 칩이 있는 자리만 비교한다.
    const want = JSON.stringify([positive(h.stacks), h.board, positive(h.winners)]);
    const got = JSON.stringify([positive(s.stacks), s.board, positive(s.won)]);
    if (want !== got) problems.push(`핸드 ${h.hand} ${i + 1}번 화면 ${got} 기록 ${want}`);
  }
  if (process.env.E2E_RECORD) appendFileSync(process.env.E2E_RECORD, JSON.stringify({ name, seed, code, hands, actions, holes, events: {}, missing }) + '\n');
  console.log(`${name} 시드 ${seed}: 핸드 ${hands.length}, 누른 버튼 ${clicks}, 확인한 화면 ${checked}, 비교한 끝 화면 ${compared}, 못 본 끝 화면 ${missing.length}`);
  expect(problems.slice(0, 10)).toEqual([]);
  // 사람만 있으면 끝 화면을 하나도 놓치지 않아야 한다. 봇끼리 이어지는 핸드는 화면이 건너뛸 수 있다.
  if (!bots) expect(missing).toEqual([]);
  expect(restarted).toBeGreaterThan(0);
  for (const page of pages) await page.context().close();
}

test('판 중간에 껐다 켜도 이어서 끝까지 진행', async ({ browser }, info) => {
  test.setTimeout(1_200_000);
  await play(browser, 3, 0, Number(process.env.E2E_SEEDS ?? '4'), `${info.project.name} 껐다 켬`);
});
