// 판정 표를 file://로 열어 두 브라우저에서 확인한다: 케이스 수, 빈 처음 상태, 새로 고침, 복사, 복사가 막힌 때, 다시 만든 표, 글에서 불러오기, 바깥 요청.
// 사용법: node verdict_check.mjs <verdict.html> <qa 폴더> <ai-results.json> <작업 폴더>      클립보드에는 확인용 글이 남는다
import { cpSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, writeFileSync } from 'node:fs'; import { createRequire } from 'node:module'; import { execFileSync } from 'node:child_process'; import { pathToFileURL, fileURLToPath } from 'node:url';
const pw = createRequire(new URL('./e2e/package.json', import.meta.url))('@playwright/test');
const [html, qa, ai, work] = process.argv.slice(2), ids = readdirSync(`${qa}/cases`).filter((f) => f.endsWith('.json')).map((f) => f.slice(0, -5)).sort(); let bad = 0;
const ok = (e, name, got) => { if (got !== true) bad++; console.log(`${got === true ? '통과' : '실패'} ${e}: ${name}${got === true ? '' : ` ${JSON.stringify(got)}`}`); };
for (const e of ['chromium', 'webkit']) {
  const dir = mkdtempSync(`${work}/verdict-${e}-`), file = `${dir}/verdict.html`, url = pathToFileURL(file).href; cpSync(html, file);
  const c = await pw[e].launchPersistentContext(`${dir}/profile`, { viewport: { width: 1280, height: 800 } }), p = await c.newPage(), outside = [], errors = [];
  p.on('request', (r) => { if (r.url() !== url) outside.push(r.url()); }); p.on('pageerror', (x) => errors.push(x.message)); p.on('dialog', (d) => d.accept()); await p.goto(url);
  const seen = await p.locator('article').evaluateAll((a) => a.map((x) => x.id)), text = () => p.locator('#text').inputValue(), pick = (id, name) => p.locator(`#${id}`).getByRole('button', { name, exact: true }).click();
  ok(e, `케이스 ${ids.length}개가 한 번씩`, JSON.stringify([...seen].sort()) === JSON.stringify(ids) && seen.length === 51 || seen.length); ok(e, '처음 것이 R08-02', seen[0] === 'R08-02' || seen[0]);
  ok(e, '처음에는 골라 둔 것이 없음', await p.locator('article button[aria-pressed=true]').count() === 0 && (await text()).match(/검수: 미선택 \| 판정: 미선택$/gm)?.length === 51); ok(e, '기대 결과가 접혀 있음', await p.locator('details[open]').count() === 0);
  await pick('R08-02', '채택'); await pick('R08-02', 'Pass'); await pick('SEC-06', '수정'); await pick('SEC-06', '확인 필요'); await p.locator('#SEC-06 textarea').fill('첫 줄\n"둘째" | <b>'); await pick('R09-01', '삭제'); await pick('R09-01', '삭제');
  const lines = ['R08-02 | 검수: 채택 | 판정: Pass', 'SEC-06 | 검수: 수정 | 판정: 확인 필요 | 메모: 첫 줄 / "둘째" | <b>', 'R09-01 | 검수: 미선택 | 판정: 미선택'], has = (t) => lines.every((l) => t.split('\n').includes(l)) || t.slice(0, 300);
  ok(e, '고른 것이 글에 나오고, 다시 누르면 취소됨', has(await text())); await p.reload(); ok(e, '새로 고쳐도 남음', has(await text())); ok(e, '고른 단추 표시도 남음', await p.locator('article button[aria-pressed=true]').count() === 4);
  await p.locator('#copy').click(); await p.waitForFunction(() => document.getElementById('copied').textContent); ok(e, '복사했다고 알림', (await p.locator('#copied').innerText()) === '복사했습니다.' || await p.locator('#copied').innerText());
  const want = await text(); await p.locator('#text').fill(''); await p.locator('#text').focus(); await p.keyboard.press('ControlOrMeta+V'); await p.waitForTimeout(300); ok(e, '붙여 넣은 글이 표의 글과 같음', (await text()) === want || (await text()).slice(0, 200));
  await p.reload(); await p.evaluate(() => { Object.defineProperty(navigator, 'clipboard', { value: { writeText: () => Promise.reject(new Error('막힘')) } }); document.execCommand = () => false; }); await p.locator('#copy').click(); await p.waitForTimeout(200);
  ok(e, '복사가 막히면 글이 골라진 칸이 나옴', await p.evaluate(() => { const t = document.getElementById('text'); return document.activeElement === t && t.selectionStart === 0 && t.selectionEnd === t.value.length && t.value.length > 1000; }) && (await p.locator('#copied').innerText()).includes('막혔습니다'));
  const data = JSON.parse(readFileSync(ai)); data.commit = '바뀐커밋'; data.cases['R08-02'].status = '실패'; writeFileSync(`${dir}/ai.json`, JSON.stringify(data)); execFileSync('python3', [fileURLToPath(new URL('./verdict.py', import.meta.url)), 'build', qa, `${dir}/ai.json`, file]);
  await p.goto(url); ok(e, 'AI 결과를 바꿔 다시 만들어도 고른 것이 남음', has(await text())); ok(e, '바뀐 AI 결과가 보임', (await p.locator('#R08-02').innerText()).includes('AI의 결과: 실패') && (await p.locator('#commit').innerText()) === '바뀐커밋'); ok(e, '판정을 고른 뒤 결과가 바뀐 것을 알림', (await p.locator('#R08-02 .warn').innerText()).includes('"통과"에서 "실패"'));
  await p.locator('#left').click(); ok(e, '안 고른 것만 보기', await p.locator('article:visible').count() === 49 || await p.locator('article:visible').count()); await p.locator('#left').click();
  await p.evaluate(() => localStorage.clear()); await p.reload(); await p.locator('#text').fill(want); await p.locator('#load').click(); ok(e, '복사해 둔 글에서 불러옴', has(await text())); await p.locator('#text').fill('R08-02 | 검수: 몰라 | 판정: Pass'); await p.locator('#load').click(); ok(e, '잘못된 글은 받지 않음', (await p.locator('#loaded').innerText()).includes('바꾸지 않았습니다') && await p.locator('#R08-02 button[aria-pressed=true]').count() === 2);
  ok(e, '바깥 주소를 부르지 않음', outside.length === 0 || outside); ok(e, '페이지 오류 없음', errors.length === 0 || errors); if (e === 'chromium') { await p.locator('#open').click(); await p.evaluate(() => scrollTo(0, 0)); await p.screenshot({ path: `${work}/verdict.png` }); } await c.close();
}
process.exit(bad ? 1 : 0);
