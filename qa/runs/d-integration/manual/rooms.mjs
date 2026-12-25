// 케이스의 방을 만들고 자리마다 열 링크를 터미널에 보여 준다. start.sh가 부른다. 저장소 맨 위에서 실행한다.
// 링크에는 자리 토큰이 들어 있다. 파일로 저장하지 않는다.
import { readFileSync } from 'node:fs';

const server = 'http://127.0.0.1:8080';
const screen = 'http://127.0.0.1:5173';

// 케이스마다 첫 핸드의 사건 가운데 앞의 몇 개를 스크립트가 미리 진행하는지. 확인할 곳 바로 앞에서 시작한다.
const cases = {
  'R08-02': 4,
  'R09-01': 4,
  'R03-02': 0,
  'R01-02': 0,
  'R12-01': 9,
  'R13-01': 0,
  'R14-01': 0,
  'R22-01': 0,
  'R18-01': 12,
  'UI-01': 0,
};

const check = process.argv[2] === '--check';
const asked = process.argv.slice(check ? 3 : 2).map((id) => id.toUpperCase());
const unknown = asked.filter((id) => !(id in cases));
if (unknown.length) {
  console.error(`\n멈춤: 없는 케이스입니다: ${unknown.join(', ')}\n쓸 수 있는 것: ${Object.keys(cases).join(' ')}`);
  process.exit(1);
}
if (check) process.exit(0);

for (const id of asked.length ? asked : Object.keys(cases)) {
  const scenario = JSON.parse(readFileSync(`qa/scenarios/${id}.json`, 'utf8'));
  const first = scenario.hands[0];
  // 덱과 칩은 시나리오 파일 그대로다. 읽는 동안 블라인드가 오르지 않게 레벨 시간만 늘린다.
  const body = {
    ...scenario,
    levelDurationSec: 36000,
    hands: [{ ...first, events: first.events.slice(0, cases[id]) }],
  };
  const response = await fetch(`${server}/api/test/scenarios`, { method: 'POST', body: JSON.stringify(body) });
  if (!response.ok) {
    console.error(`\n멈춤: ${id}의 방을 만들지 못했습니다: ${await response.text()}`);
    process.exit(1);
  }
  const { links } = await response.json();
  console.log(`\n[${id}]  자리 ${Object.keys(links).length}개`);
  for (const [seat, link] of Object.entries(links)) console.log(`  사람${seat}  ${screen}${link}`);
}
console.log(`
- 케이스마다 새 창을 하나 열고, 사람1부터 차례로 탭을 하나씩 엽니다. 탭 순서가 자리 번호가 됩니다.
- 첫 탭을 열 때까지 시계는 멈춰 있습니다. 링크를 가진 사람은 그 자리의 패를 볼 수 있으니 남에게 보내지 않습니다.
- 처음부터 다시 하려면 케이스 번호를 붙여 start.sh를 다시 실행합니다. 새 링크가 나옵니다.`);
