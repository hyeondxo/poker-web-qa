# [결함] 올인이 있으면 라운드 도중에 사이드팟이 너무 많이 나뉘어 보이는 문제

## 심각도(제안)

S3 - 화면에 보이는 팟 나누기만 틀리고 실제 칩 분배는 맞습니다. 여러 명이 올인하면 팟 표시가 베팅 금액과 카드에 가려져 읽을 수 없게 됩니다.

## 찾은 곳

휴대폰 화면에서 6명이 큰 금액을 건 장면을 보다가 찾음

## 환경과 커밋

- 커밋: `496af2f064d3993d1d574579cc9b46a9625fc875`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)
- Playwright 1.66.1의 Chromium과 WebKit 27.2

## 재현 순서

저장소 맨 위에서 테스트 모드로 켭니다.

```bash
docker compose -f compose.dev.yaml up -d --wait
POKER_TEST_CONFIG=server/test-mode.conf sbt server/run
```

아래를 `pots.mjs`로 저장하고 다른 터미널에서 `node pots.mjs`로 실행합니다. 4명, 블라인드 50/100에서 칩이 1,000인 4번이 올인한 직후입니다. 1번의 화면이 받는 값을 출력합니다.

```js
const B = process.env.BASE ?? 'http://127.0.0.1:8080';
const scenario = { formatVersion: 1, name: 'pots', button: 1, level: 2,
  seats: [{ seat: 1, stack: 3000 }, { seat: 2, stack: 3000 }, { seat: 3, stack: 3000 }, { seat: 4, stack: 1000 }],
  hands: [{ deck: [], events: [{ type: 'action', seat: 4, action: 'raise', amount: 1000 }] }] };
const r = await (await fetch(B + '/api/test/scenarios', { method: 'POST', body: JSON.stringify(scenario) })).json();
const ws = new WebSocket(`${B.replace('http', 'ws')}/ws/rooms/${r.code}`);
ws.onopen = () => ws.send(JSON.stringify({ type: 'hello', token: r.links[1].split('#')[1] }));
ws.onmessage = ({ data }) => { const m = JSON.parse(data); if (m.hand) { console.log('팟 합계', m.hand.pot, '나눈 팟', JSON.stringify(m.hand.pots)); process.exit(0); } };
```

## 기대 결과와 기준

팟 하나, 1,150(2·3·4번)입니다.

- 룰북 R13: 올인 금액이 적은 사람부터 층을 나눈다. 올인한 사람은 4번뿐이고 금액은 1,000이므로 층은 하나입니다. 블라인드 50과 100은 올인이 아니어서 층을 만들지 않습니다.
- 설계서의 화면 항목: 가운데에 팟 합계와 사이드팟을 보인다.

## 실제 결과

팟이 세 개로 나뉩니다: 150(2·3·4번), 100(3·4번), 900(4번). 화면에는 "메인 150, 사이드 1 100, 사이드 2 900"으로 보입니다.

- 6명 가운데 3명이 올인하고 한 명이 더 크게 레이즈하면 팟이 6개로 나뉩니다. 너비 375px과 1280px 모두에서 팟 표시가 베팅 금액, 카드, 딜러 버튼에 가려집니다.
- 라운드가 끝나 금액이 맞춰지면 올바르게 보입니다. 이때는 팟이 3개여도 375px에서 금액을 모두 읽을 수 있습니다.
- 실제로 나눠 주는 칩은 계산기와 모두 같습니다.

## 증거

두 번 돌려 같은 값이었습니다. 캡처(테스트 모드): 팟이 6개로 나뉜 1280px 화면과 375px 화면.

## 원인

`server/src/main/scala/poker/server/SeatView.scala`의 `handView`는 올인이 하나라도 있으면 `Pots.build(hand.committed, hand.folded)`의 결과를 그대로 보냅니다. 이 계산은 낸 금액이 다를 때마다 층을 만들기 때문에, 아직 콜하지 않은 사람의 금액도 층이 됩니다. 라운드가 끝난 뒤에만 맞는 값입니다. 고친 뒤에 여러 명이 올인한 장면에서 팟 표시가 아직 가려지는지도 확인이 필요합니다.
