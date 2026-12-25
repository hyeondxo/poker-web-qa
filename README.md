# poker-web-qa

홀덤 웹 게임을 처음부터 끝까지 만들고, AI를 활용한 QA의 전 과정을 공개 기록으로 남기는 개인 프로젝트입니다. **게임은 검증할 대상이고, 결과물의 중심은 QA 과정입니다.**

이 저장소의 글에 나오는 Leo는 저장소의 주인이고, 룰과 테스트 결과를 최종 판단하는 사람입니다.

- 게임: 사람과 봇이 함께하는 2~6인 싱글 테이블 토너먼트
- 기술: Scala와 Pekko(서버), React와 TypeScript(화면), Cassandra(저장)
- 설계: [docs/design.md](docs/design.md), [화면 시안](docs/design/ui-draft.png)

## 지금 상태

**게임의 기능 1~24와 묶음별 QA가 끝났고, 지금은 통합 QA를 하고 있습니다.** 브라우저에서 사람과 봇이 토너먼트 한 판을 끝까지 할 수 있습니다(아래 "게임 켜기").

- 기준: [룰북](docs/rulebook.md)과 [QA Plan](docs/qa-plan.md)
- 게임: 엔진, 서버([설명](server/README.md)), 화면([설명](web/README.md)). 기능의 목록은 [설계서 6절](docs/design.md#6-만드는-순서와-qa)에 있습니다.
- QA: 구현하기 전에 쓴 테스트 케이스와 묶음별 검증 결과가 [qa/](qa/README.md)에 있고, 찾은 결함은 [Issue](https://github.com/hyeondxo/poker-web-qa/issues?q=is%3Aissue)에 있습니다.
- 통합 QA: AI가 맡은 자동 검증은 끝났고, 미리 정한 기준을 모두 통과했습니다([보고서](qa/runs/d-integration/report.md)). **통합 QA는 아직 끝나지 않았습니다.** Leo의 케이스 검수, 주요 10개 직접 실행, 탐색 테스트, Chrome·Safari·iPhone 확인, 최종 판정이 남았습니다.
- 결함: 모두 18건(닫힘 16, 열림 2)입니다. 열린 것은 [높이가 낮은 휴대폰 화면에서 내 베팅 금액이 사이드팟을 가리는 문제](https://github.com/hyeondxo/poker-web-qa/issues/62)와 [범위를 벗어난 금액을 넣은 뒤 다른 행동 버튼의 첫 클릭이 무시되는 문제](https://github.com/hyeondxo/poker-web-qa/issues/63)입니다. 심각도는 AI가 제안하고 Leo가 확정했습니다(S2 1건, S3 9건, S4 7건). Issue 63만 확정 전이고, AI의 제안은 S3입니다.
- **Leo의 케이스 검수는 아직 끝나지 않았습니다.** 지금의 케이스는 AI가 쓴 초안입니다.

## 폴더

| 폴더 | 내용 |
|---|---|
| `engine/` | 룰만 계산하는 순수 Scala 모듈 |
| `scenario/` | 시나리오 파일을 엔진에서 재생하는 모듈 |
| `server/` | Pekko HTTP 서버([설명](server/README.md)) |
| `web/` | React 화면([설명](web/README.md)) |
| `oracle/` | 새 족보 평가기의 답을 대조할 TypeScript 평가기 |
| `qa/` | 테스트 케이스, 시나리오, 자동 테스트, 실행 기록 |
| `docs/` | 설계서, [룰북](docs/rulebook.md), [QA Plan](docs/qa-plan.md), [시나리오 형식](docs/scenario-format.md), 화면 시안, [AI 작업 기록](docs/ai-log/README.md) |
| `scripts/` | 공개 전 검사와 그 테스트, 비밀값 검사 |

## 게임 켜기

필요한 것: Docker(Compose 포함, 메모리 4GB 이상). 저장소 맨 위에서 실행합니다.

```bash
docker compose up -d --wait    # 처음에는 이미지를 받고 빌드하느라 몇 분 걸립니다
```

브라우저에서 http://localhost:8080 을 열고 "바로 시작"을 고르면 봇 3명과 곧바로 시작합니다. 끌 때는 `docker compose down`입니다. 진행 중인 판과 핸드 기록은 볼륨에 남아 다시 켜면 이어집니다(`docker compose down -v`는 모두 지움). 화면을 모두 닫고 30분이 지나면 그 판은 순위 없이 중단됩니다. 켠 뒤에는 인터넷이 없어도 되고, 이미지를 한 번 만든 뒤에는 `docker compose up`도 인터넷 없이 됩니다.

- 바깥에 여는 포트는 게임 주소 하나(8080)입니다. 8080을 쓰고 있으면 `POKER_PORT=8090 docker compose up -d --wait`처럼 바꿉니다.
- **휴대폰에서 하려면** 노트북과 같은 Wi-Fi에 두고, 노트북의 Wi-Fi 주소를 넣어 켭니다. 초대 링크와 QR 코드가 그 주소가 됩니다. 넣지 않으면 `localhost`입니다.

  ```bash
  POKER_PUBLIC_HOST=$(ipconfig getifaddr en0) docker compose up -d --wait    # macOS. 주소를 직접 적어도 됩니다
  ```

  저장소 맨 위의 `.env` 파일에 `POKER_PUBLIC_HOST=192.168.0.10`처럼 적어 두면 매번 적지 않아도 됩니다. 같은 Wi-Fi의 다른 기기도 이 주소로 들어올 수 있으므로 믿는 네트워크에서만 켭니다.
- 코드를 바꾼 뒤에는 `docker compose up -d --build --wait`로 이미지를 다시 만듭니다.
- 테스트 모드(시나리오 재생)는 기본으로 꺼져 있습니다. `POKER_TEST_CONFIG=server/test-mode.conf docker compose up -d --wait`로 켭니다([server/README.md](server/README.md)).

## 개발용 실행과 테스트

필요한 것: Java 21, sbt, Node 26, pnpm 10, Docker(서버를 켤 때 Cassandra)

### 코드를 바꾸면서 켜기

저장소 맨 위에서 터미널 두 개를 씁니다. 위의 Docker 실행을 켜 두었으면 먼저 `docker compose down`으로 끕니다(8080이 겹칩니다).

```bash
# 1. 저장소(Cassandra)만 Docker로 켜고 서버는 sbt로
docker compose -f compose.dev.yaml up -d --wait
sbt server/run

# 2. 화면
cd web
pnpm install --frozen-lockfile
pnpm dev
```

브라우저에서 http://localhost:5173 을 엽니다. 끌 때는 두 터미널에서 Ctrl+C를 누르고 `docker compose down`을 실행합니다. 서버 터미널에서 Ctrl+C가 듣지 않으면 `lsof -ti tcp:8080 -sTCP:LISTEN | xargs kill`로 끕니다.

### 서버와 엔진

```bash
sbt scalafmtCheckAll test    # 형식 검사와 테스트
sbt testFull                 # 저장된 결과를 쓰지 않고 모든 테스트를 다시 실행
sbt engine/checkRuntimeDependencies    # engine에 외부 실행 라이브러리가 없는지 검사
docker compose -f compose.dev.yaml up -d --wait  # 개발용 Cassandra. 끌 때는 docker compose down
sbt server/run               # http://localhost:8080, 설정은 server/README.md
```

`.sbtopts`의 `--server`는 sbt 2가 뒤에 프로세스를 남기지 않고, 명령 여러 개를 띄어 써도 되게 합니다.

라이브러리를 바꾸면 `sbt dependencyLock`으로 잠금 파일(`deps.lock`)을 다시 만듭니다.

### 족보 판정 함수

`engine` 모듈의 `poker.engine.HandEvaluator.evaluate`에 카드 5~7장을 넣으면 족보 이름(`value.category`), 비교할 수 있는 값(`value`), 그 패를 이루는 5장(`bestFive`)이 나옵니다.

```scala
import poker.engine.{Card, HandEvaluator}

val cards = "As Ks Qs Js Ts 2d 2c".split(" ").toSeq.flatMap(Card.parse)
val hand = HandEvaluator.evaluate(cards) // hand.value.category == HandCategory.StraightFlush
```

### 시나리오 재생

[시나리오 형식](docs/scenario-format.md)의 JSON 파일을 엔진에서 재생해 5절의 기록을 냅니다. 경로는 저장소 맨 위를 기준으로 읽습니다.

```bash
sbt "scenario/run 시나리오.json"                 # 기록을 화면에 씀 (sbt의 로그가 함께 나옴)
sbt "scenario/run 시나리오.json 기록.json"       # 기록을 파일로 씀
```

- 잘못된 파일, 거절된 `action`, 끝나지 않은 핸드 뒤의 핸드는 오류로 끝납니다. `level`, `advance`, `mark`, `attempt`를 쓸 수 있습니다.
- 서버에서만 쓰는 사건까지 재생하려면 서버의 테스트 모드를 씁니다([server/README.md](server/README.md)).
- 서버에서만 쓰는 사건(`disconnect` 등)과 칸(`tab`, `from`, `token`, `turn`의 기본값이 아닌 값), 자리 비움으로 시작하는 자리, 접속한 사람이 없는 상황은 오류로 알립니다.
- 차례 제한 시간은 아직 없습니다. `advance`는 레벨 시간에만 쓰이고, `turnRemainingSec`은 `null`, `extraTimeSec`은 파일의 값 그대로입니다.

저장된 게임의 핸드를 시나리오 파일로 뽑는 방법은 [server/README.md](server/README.md)의 "저장된 핸드를 시나리오 파일로 뽑기"에 있습니다.

### 화면

```bash
cd web
pnpm install --frozen-lockfile
pnpm dev                     # http://localhost:5173. 서버를 먼저 켬
pnpm lint && pnpm typecheck && pnpm test && pnpm build
```

### 족보 대조용 평가기

```bash
cd oracle
pnpm install --frozen-lockfile
pnpm test
```

## 공개 전 검사

저장소가 처음부터 공개이므로, push하기 전에 공개하면 안 되는 말이 있는지 검사합니다.

```bash
git fetch --prune                     # 먼저 원격의 상태를 맞춤
scripts/check-public.sh               # 파일과 지금 브랜치의 이름, 아직 올리지 않은 커밋을 검사
scripts/scan-secrets.sh               # gitleaks로 전체 이력의 비밀값 검사(Docker 필요)

scripts/tests/check-public.test.sh    # 검사 스크립트의 테스트
scripts/tests/scan-secrets.test.sh    # 비밀값 검사 스크립트의 테스트(Docker 필요)
```

- 금지어 목록은 저장소에 없습니다. 환경 변수 `PUBLIC_DENYLIST`가 가리키는 파일을 쓰고, 없으면 `~/.config/poker-web-qa/denylist.txt`를 씁니다. UTF-8로 한 줄에 확장 정규식 하나를 적습니다.
- 목록이 없거나 비었거나 정규식이 잘못됐으면 통과가 아니라 실패입니다.
- 이미 올린 커밋인지는 로컬에 저장된 원격 브랜치로 판단합니다. 이 정보가 낡으면 커밋을 건너뛸 수 있으므로 **먼저 `git fetch --prune`을 합니다.**
- 기본 실행은 **지금 브랜치만** 봅니다. 다른 브랜치나 태그를 올릴 때는 그 ref를 넘겨받는 pre-push 훅이 검사합니다.
- 걸리면 파일과 줄 번호만 보여 주고, 걸린 말은 보여 주지 않습니다.
- **CI에는 목록이 없어서 이 검사를 돌리지 않습니다.** CI는 gitleaks로 전체 이력에 비밀값이 있는지만 검사하고, 두 스크립트의 테스트를 돌립니다.

push할 때마다 자동으로 돌게 하려면 저장소에서 한 번 켭니다. 켜지 않았으면 push 직전에 직접 실행합니다.

```bash
git config core.hooksPath .githooks
```

## Leo와 AI의 몫

| Leo | AI |
|---|---|
| 룰의 답을 확정 | 원문을 찾고 빠진 상황을 질문 |
| 테스트 케이스 검수: 채택·수정·삭제·추가 | 룰북으로 초안 작성 |
| 주요 케이스 10개 직접 실행 | 나머지 실행과 증거 수집 |
| 탐색 테스트, iPhone 확인 | 관찰 기록 정리 |
| 전체 결과를 검수해 최종 판정, 결함의 심각도 확정 | 재현, 원인 분석, 수정, 회귀 실행 |
| 출시 가능 여부 판단 | 보고서 초안 |

앞으로의 계획까지 포함한 역할 분담입니다. 실제로 한 일은 [AI 작업 기록](docs/ai-log/README.md)에 남깁니다.

## 출처와 고지

- `oracle/`은 2026년 4월에 만든 코드를 깃 이력 없이 가져온 것입니다.
- ACR Poker의 화면 구성을 참고했고, 그 회사와 관련이 없습니다. 로고, 이름, 그림은 쓰지 않습니다.
- 실제 돈을 쓰지 않습니다. 결제, 환전, 상금이 없습니다.
