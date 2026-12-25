// 시나리오 파일을 테스트 모드의 서버에 넣고 5절의 기록을 폴더에 저장한다. 접속 주소(links)는 저장하지 않는다.
// 사용법: node scenario.mjs <서버 주소> <기록 폴더> <시나리오.json...>
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { basename } from 'node:path';
export async function replay(base, body, stopAt) {
  const r = await fetch(base + '/api/test/scenarios' + (stopAt ? '?stopAt=' + stopAt : ''), { method: 'POST', body: typeof body === 'string' ? body : JSON.stringify(body), signal: AbortSignal.timeout(120000) });
  const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch {}
  return { status: r.status, json, text };
}
if (process.argv[1].endsWith('scenario.mjs')) {
  const [base, out, ...files] = process.argv.slice(2); mkdirSync(out, { recursive: true }); let bad = 0;
  for (const f of files) {
    const r = await replay(base, readFileSync(f, 'utf8')); const id = basename(f, '.json');
    if (r.status !== 200) { bad++; console.log(id, r.status, r.text.slice(0, 300)); continue; }
    writeFileSync(`${out}/${id}.json`, JSON.stringify(r.json.record, null, 1));
  }
  console.log(`재생 ${files.length}, 실패 ${bad}`);
}
