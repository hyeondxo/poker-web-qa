import type { Page } from '@playwright/test';

// 같은 자리는 마지막 연결 하나만 쓸 수 있다(ON08). 그래서 화면을 연 자리는 API 연결 대신 화면의 WebSocket으로 읽고 보낸다.
export async function attach(page: Page, seat: any) {
  if (seat.page === page) return;
  seat.page = page;
  await page.addInitScript(() => { const W = window.WebSocket; window.WebSocket = class extends W { constructor(url: string | URL, p?: string | string[]) { super(url, p); (window as any).__ws = this; } }; });
  page.on('websocket', (w) => w.on('framereceived', (f) => seat.receive(String(f.payload))));
  seat.send = (m: unknown) => { page.evaluate((x) => (window as any).__ws.send(x), typeof m === 'string' ? m : JSON.stringify(m)).catch(() => {}); };
}

/** 화면에 보이는 요소의 겹침과 넘침. 스크롤로 볼 수 있는 것은 넘침으로 세지 않는다. */
export const audit = (page: Page) => page.evaluate(() => {
  const out: string[] = [], de = document.documentElement; if (de.scrollWidth > de.clientWidth + 1) out.push(`가로 넘침 ${de.scrollWidth}>${de.clientWidth}`);
  const all = [...document.querySelectorAll<HTMLElement>('[data-testid]')].filter((e) => e.getClientRects().length); const box = (e: Element) => e.getBoundingClientRect();
  for (const e of all) { const b = box(e); if (b.width && (b.left < -1 || b.right > de.clientWidth + 1)) out.push(`옆으로 나감 ${e.dataset.testid}`); }
  for (const e of [...document.querySelectorAll<HTMLElement>('button,a,input')].filter((x) => x.getClientRects().length && !(x as HTMLButtonElement).disabled)) { e.scrollIntoView({ block: 'nearest' }); const b = box(e), t = document.elementFromPoint(b.left + b.width / 2, b.top + b.height / 2); if (!t || !(e === t || e.contains(t) || t.contains(e))) out.push(`가려진 버튼 ${e.dataset.testid ?? e.textContent} ← ${(t as HTMLElement)?.dataset?.testid ?? t?.className}`); }
  scrollTo(0, 0);
  const groups = all.filter((e) => /^(seat-(name|stack|status|bet|won|offline|cards)-\d|board-card-\d|pot$|side-pots|dealer-button|extra-time-\d|time-bar-\d|blinds|level-time|players-left|hand-number|unit-toggle|table-leave|finished|action-log|action-bar)/.test(e.dataset.testid!));
  for (let i = 0; i < groups.length; i++) for (let j = i + 1; j < groups.length; j++) { const p = groups[i], q = groups[j]; if (p.contains(q) || q.contains(p)) continue; const a = box(p), b = box(q); const w = Math.min(a.right, b.right) - Math.max(a.left, b.left), h = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top); if (w > 2 && h > 2) { const part = Math.round((100 * w * h) / Math.min(a.width * a.height, b.width * b.height)); if (part >= 10) out.push(`겹침 ${p.dataset.testid} × ${q.dataset.testid} ${part}%`); } }
  return out;
});
