# [결함] 휴대폰 너비에서 베팅 금액이 다른 사람의 스택 숫자를 가리는 문제

## 심각도(제안)

S3 - 상대의 남은 칩을 읽을 수 없어 베팅 판단에 영향을 줍니다. 휴대폰 너비에서만 생기고 다음 라운드가 되면 사라집니다.

## 찾은 곳

휴대폰 화면에서 6명이 큰 금액을 건 장면을 보다가 찾음

## 환경과 커밋

- 커밋: `496af2f064d3993d1d574579cc9b46a9625fc875`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)
- Playwright 1.66.1의 Chromium과 WebKit 27.2, 화면 375×667과 390×844

## 재현 순서

저장소 맨 위에서 켭니다.

```bash
docker compose -f compose.dev.yaml up -d --wait
POKER_TEST_CONFIG=server/test-mode.conf sbt server/run
pnpm --dir web install && pnpm --dir web dev      # 다른 터미널
```

또 다른 터미널에서 실행해 나온 주소를 브라우저에서 열고, 개발자 도구로 화면을 375×667로 줄입니다.

```bash
S='{"formatVersion":1,"name":"bets","button":6,"level":6,"seats":[{"seat":1,"stack":13000},{"seat":2,"stack":13000},{"seat":3,"stack":13000},{"seat":4,"stack":13000},{"seat":5,"stack":13000},{"seat":6,"stack":13000}],"hands":[{"deck":[],"events":[{"type":"action","seat":3,"action":"raise","amount":1200},{"type":"action","seat":4,"action":"raise","amount":2950},{"type":"action","seat":5,"action":"raise","amount":5750},{"type":"action","seat":6,"action":"raise","amount":10850}]}]}'
echo "http://localhost:5173$(curl -s -d "$S" localhost:8080/api/test/scenarios | sed 's/.*"links":{"1":"\([^"]*\)".*/\1/')"
```

## 기대 결과와 기준

여섯 명의 스택을 모두 읽을 수 있습니다. 설계서의 화면 항목은 휴대폰 세로 화면(너비 375px)부터 맞추고, 자리마다 스택을, 베팅한 사람 앞에 금액을 보이게 정합니다.

## 실제 결과

- 왼쪽 위와 오른쪽 위 자리의 베팅 금액이 그 자리의 스택 숫자를 덮습니다. 3번의 11,800은 앞의 "11,8"만, 5번의 7,250은 "50"만 보입니다. 스택 칸의 26~39%가 가려집니다.
- 왼쪽 아래와 오른쪽 아래 자리에서는 베팅 금액이 카드 뒷면을 45% 안팎 덮습니다. 패가 공개된 화면에서 가려지는지는 보지 않았습니다.
- 1280×800에서는 겹치지 않습니다.
- 두 브라우저, 두 크기에서 모두 같습니다. 플랍의 베팅에서도 같습니다.

## 증거

브라우저에서 두 요소가 겹치는 넓이를 재고 캡처로 확인했습니다. 두 번 돌려 같았습니다.

## 원인

추측: 휴대폰 배치에서 `web/src/styles.scss`의 `.chip-bet` 위치가 위쪽 두 자리의 이름표와 너무 가깝습니다.
