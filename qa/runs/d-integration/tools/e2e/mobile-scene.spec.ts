import { expect, test } from '@playwright/test';
import { audit } from './attach';
// 6명, 큰 금액, 사이드팟, "자리 비움"과 "끊김"이 함께 있는 자리를 375×667에서 본다. 테스트 모드의 서버에서 돌린다.
const base = process.env.E2E_BASE_URL!;
const act = (seat: number, action: string, amount?: number) => ({ type: 'action', seat, action, ...(amount ? { amount } : {}) });
const six = (x: Record<number, object> = {}) => [1, 2, 3, 4, 5, 6].map((seat) => ({ seat, stack: 13000, ...x[seat] }));
const scenes: [string, object, number][] = [
  ['bets', { seats: six(), button: 6, level: 6, hands: [{ deck: [], events: [act(3, 'raise', 1200), act(4, 'raise', 2950), act(5, 'raise', 5750), act(6, 'raise', 10850), { type: 'mark', name: 'm' }] }] }, 1],
  ['sidepots', { seats: six({ 3: { stack: 1375 }, 4: { stack: 2950 }, 5: { stack: 5750 } }), button: 6, level: 6, hands: [{ deck: [], events: [act(3, 'raise', 1375), act(4, 'raise', 2950), act(5, 'raise', 5750), act(6, 'raise', 11250), { type: 'mark', name: 'm' }] }] }, 1],
  ['flopbets', { seats: six(), button: 6, level: 6, hands: [{ deck: [], events: [act(3, 'call'), act(4, 'call'), act(5, 'call'), act(6, 'call'), act(1, 'call'), act(2, 'check'), act(1, 'bet', 1250), act(2, 'raise', 2950), act(3, 'call'), act(4, 'call'), act(5, 'raise', 11600), act(6, 'call')] }] }, 1],
  // 사이드팟 하나, 베팅 라운드가 끝난 뒤 다음 라운드의 베팅까지. 사이드팟이 팟 규칙대로 두 층일 때도 가려지는지 본다.
  ['side1', { seats: six({ 3: { stack: 1375 } }), button: 6, level: 6, hands: [{ deck: [], events: [act(3, 'raise', 1375), act(4, 'call'), act(5, 'fold'), act(6, 'fold'), act(1, 'fold'), act(2, 'call'), act(2, 'bet', 1250), act(4, 'call'), { type: 'mark', name: 'm' }] }] }, 2],
  ['side1bet', { seats: six({ 3: { stack: 1375 } }), button: 6, level: 6, hands: [{ deck: [], events: [act(3, 'raise', 1375), act(4, 'call'), act(5, 'fold'), act(6, 'fold'), act(1, 'fold'), act(2, 'call'), act(2, 'bet', 1250), act(4, 'call'), act(2, 'bet', 2950)] }] }, 4],
  // 라운드가 끝난 뒤의 팟 세 개(메인, 사이드 1, 사이드 2)
  ['threepots', { seats: six({ 3: { stack: 1375 }, 4: { stack: 2950 } }), button: 6, level: 6, hands: [{ deck: [], events: [act(3, 'raise', 1375), act(4, 'raise', 2950), act(5, 'call'), act(6, 'call'), act(1, 'fold'), act(2, 'call'), act(2, 'bet', 1250), act(5, 'call'), act(6, 'call'), { type: 'mark', name: 'm' }] }] }, 2],
  ['awaycut', { seats: six(), button: 6, level: 2, hands: [{ deck: [], events: [{ type: 'leave', seat: 2 }, { type: 'leave', seat: 1 }, { type: 'disconnect', seat: 4 }, { type: 'advance', seconds: 16 }] }] }, 3],
];
for (const [name, body, seat] of scenes) for (const size of [{ width: 375, height: 667 }, { width: 390, height: 844 }, { width: 1280, height: 800 }])
  test(`${name} ${size.width}`, async ({ browser }, info) => {
    const r = await (await fetch(`${base}/api/test/scenarios`, { method: 'POST', body: JSON.stringify({ formatVersion: 1, name, ...body }) })).json(); if (!r.links) throw new Error(JSON.stringify(r));
    const p = await (await browser.newContext({ viewport: size })).newPage(); await p.goto(r.links[seat]); await expect(p.getByTestId('table')).toBeVisible(); await p.waitForTimeout(400); const a = await audit(p);
    console.log(`${info.project.name} ${name} ${size.width}: ${a.filter((x) => !/× (seat-name|time-bar)/.test(x)).join(' | ') || '겹침 없음'}`); await p.screenshot({ path: `${process.env.E2E_OUT}/${info.project.name}-${name}-${size.width}.png` });
  });
