import { expect, test, type Page } from '@playwright/test';
// 테이블에서 읽어야 하는 글자(이름, 스택, 상태, 팟, 베팅 금액)와 카드가 다른 요소에 가려지는지 픽셀로 잰다(Issue 48, 49).
// 6명, 큰 금액, 팟 여러 개. 모든 자리의 시점으로 본다. 테스트 모드의 서버에서 돌린다. SIZES=375x667,... 로 크기를 바꾼다.
const base = process.env.E2E_BASE_URL!;
const sizes = (process.env.SIZES ?? '375x667,390x844,1280x800,1024x768,800x600').split(',').map((s) => s.split('x').map(Number));
const act = (seat: number, action: string, amount?: number) => ({ type: 'action', seat, action, ...(amount ? { amount } : {}) });
const six = (x: Record<number, object> = {}) => [1, 2, 3, 4, 5, 6].map((seat) => ({ seat, stack: 13000, ...x[seat] }));
const opening = [act(3, 'raise', 1375), act(4, 'raise', 2950), act(5, 'raise', 5750), act(6, 'raise', 11250)];
const shorts = six({ 3: { stack: 1375 }, 4: { stack: 2950 }, 5: { stack: 5750 } });
const scenes: Record<string, { seats: object[]; events: object[]; finish?: boolean }> = {
  // 블라인드만 낸 첫 차례
  blinds: { seats: six(), events: [] },
  bets: { seats: six(), events: [act(3, 'raise', 1200), act(4, 'raise', 2950), act(5, 'raise', 5750), act(6, 'raise', 10850)] },
  // 올인 셋과 베팅: 팟 네 개와 모두의 베팅 금액
  fourpots: { seats: shorts, events: opening },
  // 라운드가 끝나 팟 세 개, 두 사람의 베팅
  flopbets: { seats: six({ 3: { stack: 1375 }, 4: { stack: 2950 } }), events: [act(3, 'raise', 1375), act(4, 'raise', 2950), act(5, 'call'), act(6, 'call'), act(1, 'call'), act(2, 'call'), act(1, 'bet', 1250), act(2, 'raise', 3950), act(5, 'call')] },
  // 올인 넷, 다섯 팟
  fivepots: { seats: six({ 1: { stack: 8850 }, 3: { stack: 1375 }, 4: { stack: 2950 }, 5: { stack: 5750 } }), events: [act(3, 'raise', 1375), act(4, 'raise', 2950), act(5, 'raise', 5750), act(6, 'call'), act(1, 'raise', 8850), act(2, 'raise', 12550)] },
  sixpots: { seats: six({ 1: { stack: 8850 }, 2: { stack: 20000 }, 3: { stack: 1375 }, 4: { stack: 2950 }, 5: { stack: 5750 }, 6: { stack: 11250 } }), events: [act(3, 'raise', 1375), act(4, 'raise', 2950), act(5, 'raise', 5750), act(6, 'raise', 11250), act(1, 'call'), act(2, 'raise', 19000)].slice(0, 5) },
  // 마지막 사람이 화면에서 콜하면 모두 공개된다. 공개되는 동안 계속 잰다.
  reveal: { seats: six({ 1: { stack: 8850 }, 3: { stack: 1375 }, 4: { stack: 2950 }, 5: { stack: 5750 } }), events: [act(3, 'raise', 1375), act(4, 'raise', 2950), act(5, 'raise', 5750), act(6, 'raise', 13000), act(1, 'call')], finish: true },
};
const measure = (page: Page) => page.evaluate(() => {
  type Box = { id: string; x: number; y: number; r: number; b: number };
  const text = (e: Element): DOMRect | null => { const r = document.createRange(); r.selectNodeContents(e); const b = r.getBoundingClientRect(); return b.width ? b : null; };
  const list: Box[] = [], add = (id: string, b: DOMRect | null) => { if (b && b.width && b.height) list.push({ id, x: b.left, y: b.top, r: b.right, b: b.bottom }); };
  for (const e of document.querySelectorAll<HTMLElement>('[data-testid]')) {
    const id = e.dataset.testid!; if (!e.getClientRects().length) continue;
    if (/^seat-(name|stack|status)-\d$/.test(id)) add(id, text(e));
    else if (/^(seat-(bet|won)-\d|pot|dealer-button|board-card-\d|extra-time-\d)$/.test(id)) add(id, e.getBoundingClientRect());
    else if (/^seat-cards-\d$/.test(id)) [...e.querySelectorAll('[data-card]')].forEach((c, i) => add(`${id}.${i}`, c.getBoundingClientRect()));
    else if (id === 'side-pots') [...e.children].forEach((c, i) => add(`side-pot-${i}`, c.getBoundingClientRect()));
  }
  const out: Record<string, string> = {}, seat = (s: string) => s.match(/^seat-\w+-(\d)/)?.[1];
  for (let i = 0; i < list.length; i++) for (let j = i + 1; j < list.length; j++) {
    const p = list[i], q = list[j]; if (seat(p.id) && seat(p.id) === seat(q.id) && !/bet|won/.test(p.id + q.id)) continue;
    const w = Math.min(p.r, q.r) - Math.max(p.x, q.x), h = Math.min(p.b, q.b) - Math.max(p.y, q.y); if (w > 0.5 && h > 0.5) out[`${p.id} × ${q.id}`] = `${w.toFixed(0)}×${h.toFixed(0)}`;
  }
  const de = document.documentElement; if (de.scrollWidth > de.clientWidth + 1) out['가로 넘침'] = String(de.scrollWidth - de.clientWidth);
  // 행동 버튼과 금액 조절이 스크롤 없이 창 안에 있고, 가운데를 눌렀을 때 그것이 눌리는지
  const buttons = [...document.querySelectorAll<HTMLElement>('[data-testid^="action-"]:not([data-testid="action-bar"]):not([data-testid="action-log"]), [data-testid^="amount-"]:not([data-testid="amount-hint"])')].filter((e) => /^(action-(fold|check|call|bet|raise)|amount-)/.test(e.dataset.testid!) && e.getClientRects().length);
  const hidden = buttons.flatMap((e) => { const b = e.getBoundingClientRect(), t = document.elementFromPoint((b.left + b.right) / 2, (b.top + b.bottom) / 2); return b.bottom > innerHeight + 0.5 || b.right > innerWidth + 0.5 || b.top < 0 || !t || !(e === t || e.contains(t)) ? [`${e.dataset.testid} 아래로 ${Math.max(0, b.bottom - innerHeight).toFixed(0)}px`] : []; });
  return { buttons: buttons.length, hidden, out, pots: list.filter((x) => x.id.startsWith('side-pot')).length, open: [...document.querySelectorAll<HTMLElement>('[data-testid^="seat-cards-"] [data-card]')].filter((c) => c.dataset.card).length };
});
for (const [name, sc] of Object.entries(scenes)) for (const [width, height] of sizes)
  test(`${name} ${width}x${height}`, async ({ browser }, info) => {
    const put = async () => { const r = await (await fetch(`${base}/api/test/scenarios`, { method: 'POST', body: JSON.stringify({ formatVersion: 1, name, seats: sc.seats, button: 6, level: 6, hands: [{ deck: [], events: sc.events }] }) })).json(); if (!r.links) throw new Error(JSON.stringify(r)); return r; };
    const r = await put(), found = new Map<string, Map<string, string>>(); let pots = 0, open = 0, samples = 0, buttons = 0; const hidden = new Set<string>();
    const pages = await Promise.all([1, 2, 3, 4, 5, 6].map(async (s) => { const p = await (await browser.newContext({ viewport: { width, height } })).newPage(); await p.goto(r.links[s]); await expect(p.getByTestId('table')).toBeVisible(); return p; }));
    await pages[0].waitForTimeout(400);
    const look = async () => { samples++; const all = await Promise.all(pages.map(measure)); for (const m of all) { buttons = Math.max(buttons, m.buttons); m.hidden.forEach((x) => hidden.add(x)); } all.forEach((m, i) => { pots = Math.max(pots, m.pots); open = Math.max(open, m.open); for (const [k, v] of Object.entries(m.out)) { if (!found.has(k)) found.set(k, new Map()); found.get(k)!.set(String(i + 1), v); } }); return all; };
    const shot = (w: string, i = 0) => pages[i].screenshot({ path: `${process.env.E2E_OUT}/${info.project.name}-${name}-${width}${w}.png` });
    await look(); await shot(''); await shot('-seat4', 3);
    if (sc.finish) { found.clear(); await pages[1].getByTestId('action-fold').click(); const end = Date.now() + 6500; let shots = 0; while (Date.now() < end) { const all = await look(); if (all[0].open > 2 && shots < 3) { await shot(`-open${shots++}`); await pages[0].waitForTimeout(500); } await pages[0].waitForTimeout(60); } }
    const lines = [...found].map(([k, v]) => `   ${k}: ${[...v].map(([s, x]) => `${s}번 시점 ${x}`).join(', ')}`);
    console.log(`${info.project.name} ${name} ${width}x${height}: 팟 ${pots}개, 공개된 카드 최대 ${open}장, 표본 ${samples}, 행동 버튼 ${buttons}개${hidden.size ? ` 가운데 안 보임: ${[...hidden].join(', ')}` : ' 모두 보임'}, 겹친 쌍 ${lines.length}\n${lines.join('\n')}`);
    for (const p of pages) await p.context().close();
  });
