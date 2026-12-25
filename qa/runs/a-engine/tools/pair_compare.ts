// PairSample이 쓴 결과를 oracle의 평가기로 다시 구해 비교한다. esbuild로 묶어 node로 돌린다(README.md 참고).
// 인자: <PairSample의 출력 파일>
import { createReadStream } from 'node:fs';
import { createInterface } from 'node:readline';
import { LookupTableEvaluator } from '@poker/hand-evaluator';
import { evaluate7Cards } from './packages/hand-evaluator/src/reference.js';

const table = LookupTableEvaluator.create();
const lines = createInterface({ input: createReadStream(process.argv[2]) });
let n = 0, badTable = 0, badReference = 0;
const count: Record<string, number> = { '1': 0, '0': 0, '-1': 0 };
for await (const line of lines) {
  const v = line.trim().split(' ').map(Number);
  // 엔진 번호(숫자*4+무늬)를 oracle 번호(무늬*13+숫자)로 바꾼다. 무늬 순서는 둘 다 c d h s.
  const c = v.slice(0, 9).map((x) => (x % 4) * 13 + Math.floor(x / 4));
  const a = [c[0], c[1], ...c.slice(4)], b = [c[2], c[3], ...c.slice(4)];
  const t = Math.sign(table.evaluate(a).score - table.evaluate(b).score);
  const r = Math.sign(evaluate7Cards(a) - evaluate7Cards(b));
  n++; count[String(v[9])]++;
  if (t !== v[9]) { badTable++; if (badTable <= 10) console.log('표 평가기와 다름', line, t); }
  if (r !== v[9]) { badReference++; if (badReference <= 10) console.log('기준 평가기와 다름', line, r); }
}
console.log(`비교한 쌍 ${n}, 앞사람 승 ${count['1']}, 무승부 ${count['0']}, 뒷사람 승 ${count['-1']}, 표 평가기와 다름 ${badTable}, 기준 평가기와 다름 ${badReference}`);
process.exit(badTable + badReference ? 1 : 0);
