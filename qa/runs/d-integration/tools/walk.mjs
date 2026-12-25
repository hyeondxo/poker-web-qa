// 순서표(steps.mjs)를 화면에서 그대로 따라가 본다. start.sh가 보여 준 링크를 읽어, 한 창에 탭을 자리 번호 순서로 열고 적힌 이름의 단추를 누른다.
// 사용법: node walk.mjs <start.sh의 출력 파일> <결과 폴더> <chromium|webkit> [케이스...]
// PACE=4000을 주면 단계마다 4초를 두어 사람의 빠르기에 가깝게 한다.
// 결과에는 링크와 토큰을 적지 않는다. 캡처에도 주소창이 없다.
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { cases } from './steps.mjs';
const { chromium, webkit } = createRequire(new URL('./e2e/package.json', import.meta.url))('@playwright/test');
const [file, out, engine, ...only] = process.argv.slice(2); mkdirSync(out, { recursive: true }); const pace = Number(process.env.PACE ?? 0);
const links = {}; let now;
for (const line of readFileSync(file, 'utf8').split('\n')) { const c = /^\[(\S+)\]/.exec(line), l = /^\s+사람(\d)\s+(http\S+)/.exec(line); if (c) links[now = c[1]] = {}; else if (l) links[now][l[1]] = l[2]; }
const browser = await { chromium, webkit }[engine].launch();
const buttons = (p) => p.getByTestId('action-bar').locator('.buttons button').evaluateAll((b) => b.map((x) => { const t = (s) => x.querySelector(s)?.textContent.trim() ?? ''; return `${t('span')} ${t('b')}`.trim(); }));
const log = (p) => p.getByTestId('action-log').locator('li').allInnerTexts();
const until = async (what, f, ms = 12000) => { const end = Date.now() + ms; let last; for (;;) { try { last = await f(); if (last === true) return; } catch (e) { last = e.message.split('\n')[0]; } if (Date.now() > end) throw new Error(`${what}: ${JSON.stringify(last)}`); await new Promise((r) => setTimeout(r, 100)); } };
const same = (got, want) => JSON.stringify(got) === JSON.stringify(want) || got;

async function check(p, c) {
  const num = async (id) => Number((await p.getByTestId(id).innerText()).replace(/\D/g, ''));
  if (c.hand) await until(`핸드 #${c.hand}`, async () => same(await p.getByTestId('table').getAttribute('data-hand'), String(c.hand)), 60000);
  if (c.log) for (const want of c.log) await until(`기록에 "${want}"`, async () => (await log(p)).some((l) => l.includes(want)) || (await log(p)));
  if (c.noLog && (await log(p)).some((l) => l.includes(c.noLog))) throw new Error(`기록에 "${c.noLog}"이(가) 있음`);
  if (c.order) await until('공개 순서', async () => same((await log(p)).filter((l) => /공개|버림/.test(l)), c.order));
  if (c.stacks) await until('칩', async () => same(await Promise.all(c.stacks.map((_, i) => num(`seat-stack-${i + 1}`))), c.stacks));
  for (const [s, v] of Object.entries(c.stack ?? {})) await until(`사람${s}의 칩`, async () => same(await num(`seat-stack-${s}`), v));
  for (const [s, v] of Object.entries(c.status ?? {})) await until(`사람${s}의 순위`, async () => same(await p.getByTestId(`seat-status-${s}`).innerText(), v));
  if (c.buttons) await until('단추', async () => same(await buttons(p), c.buttons));
  if (c.type) { await p.getByTestId('amount-input').fill(String(c.type)); await until(`${c.type}을 넣은 때의 단추`, async () => { const b = await buttons(p); return (b.includes(c.disabled) && (await p.getByTestId('action-raise').isDisabled()) && (await p.getByTestId('amount-hint').innerText()).includes(c.hint)) || b; }); }
  if (c.button) await until('버튼의 자리', async () => same(await p.getByTestId('dealer-button').getAttribute('data-seat'), String(c.button)));
  if (c.board) await until('보드', async () => same(await p.getByTestId('board').locator('[data-card]').count(), c.board));
  if (c.acting) await until('차례', async () => same(await p.getByTestId(`seat-${c.acting}`).getAttribute('data-acting'), 'true'));
  if (c.pot) await until('합계', async () => same(await num('pot'), c.pot));
  for (const [s, v] of Object.entries(c.faces ?? {})) await until(`사람${s}의 앞면 카드`, async () => same(await p.getByTestId(`seat-cards-${s}`).locator('[data-card]').count(), v));
}

const one = async (c) => {
  const context = await browser.newContext({ viewport: { width: 1280, height: 800 } }), tabs = {}, t0 = Date.now(), row = { id: c.id, pass: false, steps: 0 };
  try {
    for (const [seat, link] of Object.entries(links[c.id])) { const p = tabs[seat] = await context.newPage(); await p.goto(link); await p.getByTestId('table').waitFor(); }
    for (const [seat, p] of Object.entries(tabs)) { const me = await p.getByTestId(`seat-name-${seat}`).innerText(); if (me !== `사람${seat} (나)`) throw new Error(`탭 ${seat}의 자리가 ${me}`); }
    row.openedMs = Date.now() - t0;
    for (const [i, s] of c.steps.entries()) {
      const p = tabs[s.seat]; await p.bringToFront(); if (pace) await p.waitForTimeout(pace); row.at = `${i + 1}번 사람${s.seat} ${s.label ?? s.text.slice(0, 30)}`;
      if (s.text) { await check(p, s.check); if (s === c.steps.findLast((x) => x.text)) await p.screenshot({ path: `${out}/${c.id}.png` }); if (s.check.next) await check(p, { hand: s.check.next }); }
      else if (s.pre) { const b = p.getByTestId('pre-actions').getByRole('button', { name: s.label, exact: true }); await b.click(); if ((await b.getAttribute('aria-pressed')) !== 'true') throw new Error('미리 고른 표시가 없음'); }
      else {
        await until('내 차례의 단추', async () => (await buttons(p)).length > 0 || '없음');
        if (s.value) await p.getByTestId('amount-input').fill(String(s.value));
        if (s.preset) await p.getByRole('button', { name: '올인', exact: true }).click();
        await until(`단추 "${s.label}"`, async () => (await buttons(p)).includes(s.label) || (await buttons(p)));
        const turn = await p.getByTestId('table').getAttribute('data-turn'), index = (await buttons(p)).indexOf(s.label);
        await p.getByTestId('action-bar').locator('.buttons button').nth(index).click();
        await until('누른 뒤 차례가 넘어감', async () => (await p.getByTestId('table').getAttribute('data-turn')) !== turn || (await buttons(p)).length === 0 || '그대로');
      }
      row.steps++;
    }
    if ((await Promise.all(Object.values(tabs).map(log))).flat().some((l) => l.includes('시간 초과'))) throw new Error('시간 초과가 있었음');
    row.pass = true; delete row.at;
  } catch (e) { row.error = e.message; await (tabs[1] ?? Object.values(tabs)[0])?.screenshot({ path: `${out}/${c.id}-stuck.png` }).catch(() => {}); }
  row.ms = Date.now() - t0; await context.close(); return row;
};
// 케이스마다 방이 달라 서로 영향이 없다. 동시에 돌려 다음 핸드를 기다리는 시간을 겹친다.
const rows = await Promise.all(cases.filter((c) => !only.length || only.includes(c.id)).map(one)); await browser.close();
const text = rows.map((r) => `${r.pass ? '통과' : '실패'} ${r.id}  ${r.steps}/${cases.find((c) => c.id === r.id).steps.length}단계  ${(r.ms / 1000).toFixed(1)}초${r.error ? `  ${r.at}: ${r.error}` : ''}`).join('\n');
writeFileSync(`${out}/result.txt`, `브라우저: ${engine}, 단계 사이 ${pace / 1000}초\n${text}\n`); console.log(text); process.exit(rows.some((r) => !r.pass) ? 1 : 0);
