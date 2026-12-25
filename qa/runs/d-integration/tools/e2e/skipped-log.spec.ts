import { expect, test } from '@playwright/test';
// 사람이 올인해 탈락한 뒤 봇끼리 빠르게 진행하면 화면이 핸드를 건너뛴다. 그때도 기록 창이 화면의 핸드와 같은 핸드를 보이는지, 다른 핸드의 줄이 섞이지 않는지 본다.
// 봇 지연과 핸드 사이가 0인 서버에서 돌린다. 줄의 수는 서버 기록의 행동 수와 블라인드로 비교한다.
test('건너뛴 핸드의 기록 창', async ({ browser, request }, info) => {
  test.setTimeout(90_000);
  let samples = 0, wrong = 0, compared = 0, bad = 0; const seen = new Set<number>(), notes: string[] = [];
  for (let round = 0; round < 3; round++) {
    const p = await (await browser.newContext()).newPage(); const got = new Map<number, string[]>();
    await p.goto('/'); await p.getByTestId('tab-new').click(); await p.getByTestId('nickname-input').fill('사람'); await p.getByTestId('home-submit').click();
    const code = (await p.getByTestId('room-code').innerText()).trim(); for (let i = 2; i <= 6; i++) await p.getByTestId(`add-bot-${i}`).click(); await p.getByTestId('start-button').click(); await expect(p.getByTestId('table')).toBeVisible();
    const end = Date.now() + 18_000;
    while (Date.now() < end) {
      const s = await p.evaluate(() => { const g = (i: string) => document.querySelector<HTMLElement>(`[data-testid="${i}"]`); const l = g('action-log');
        const go = document.querySelector<HTMLButtonElement>('[data-testid="preset-all-in"]:not(:disabled)'); if (go) { go.click(); } 
        return { t: g('table')?.dataset.hand, l: l?.dataset.hand, lines: [...(l?.querySelectorAll('li') ?? [])].map((x) => x.textContent ?? ''), up: !!go, call: !!document.querySelector('[data-testid="action-call"]:not(:disabled)'), end: !!g('finished') }; });
      if (s.up) await p.locator('[data-testid="action-raise"],[data-testid="action-bet"]').first().click({ timeout: 300 }).catch(() => {}); else if (s.call) await p.getByTestId('action-call').click({ timeout: 300 }).catch(() => {});
      if (s.end) break; samples++; if (s.t !== s.l) { wrong++; notes.push(`테이블 ${s.t} 기록 창 ${s.l}`); } if (s.l) { got.set(Number(s.l), s.lines); seen.add(round * 10000 + Number(s.l)); } await p.waitForTimeout(15);
    }
    const last = Math.max(...got.keys()); for (const [n, lines] of got) { if (n >= last) continue; const r = await request.get(`/api/rooms/${code}/hands/${n}/actions`); if (!r.ok()) continue; const a = (await r.json()).actions.length;
      compared++; const acted = lines.filter((x) => /폴드|체크|콜|벳|레이즈|올인/.test(x)).length; if (acted > a) { bad++; notes.push(`핸드 ${n}: 창 ${acted}줄, 기록 ${a}개`); } }
    console.log(`${info.project.name} ${round + 1}: 본 핸드 ${got.size}, 마지막 핸드 ${last}`); await p.context().close();
  }
  console.log(`${info.project.name}: 표본 ${samples}, 핸드가 다른 표본 ${wrong}, 비교한 핸드 ${compared}, 줄이 더 많은 핸드 ${bad} ${notes.slice(0, 3).join(' / ')}`); expect([wrong, bad]).toEqual([0, 0]);
});
