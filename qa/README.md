# 테스트 케이스를 읽는 법

케이스는 룰북만 보고, 게임을 구현하기 전에 썼습니다. 구현하는 세션에 보이지 않도록 QA 빌드를 정할 때까지 `qa-cases` 브랜치에만 두었습니다. 지금은 AI가 쓴 초안이고, Leo의 검수는 아직 끝나지 않았습니다.

- `cases/`: 케이스 하나가 파일 하나입니다. 번호 `R03-02`는 룰 R03의 두 번째 케이스입니다. `ON`은 온라인 룰, `SEC`는 보안, `UI`는 화면 조작입니다.
- `scenarios/`: 케이스의 상황을 만드는 파일입니다. 형식은 [시나리오 파일의 형식](../docs/scenario-format.md)에 있습니다.
- `tools/`, `e2e/`: 계속 쓰는 검증 도구와 브라우저 테스트입니다. CI에서도 돕니다(아래 "돌리는 법").
- `runs/a-engine/`: 묶음 A(엔진, 기능 1~8)를 검증한 [보고서](runs/a-engine/report.md)와 결과, 증거, 다시 돌리는 도구입니다.
- `runs/b-first-game/`: 묶음 B(첫 한 판, 기능 9~15)를 검증하고 고친 뒤 다시 확인한 [보고서](runs/b-first-game/report.md)와 결과, 증거, 다시 돌리는 도구입니다.
- `runs/c-online/`: 묶음 C(온라인 룰과 마무리, 기능 16~24)와 전체 회귀를 검증하고 고친 뒤 두 번 다시 확인한 [보고서](runs/c-online/report.md)와 결과, 증거, 다시 돌리는 도구입니다.
- `runs/d-integration/`: QA 빌드 `qa-1`의 통합 QA에서 AI가 맡은 자동 검증의 [보고서](runs/d-integration/report.md)와 [재기 전에 정한 기준](runs/d-integration/criteria.md), 결과, 증거, 도구입니다. Leo가 직접 할 것은 [manual/](runs/d-integration/manual/README.md)에 있고 아직 하지 않았습니다. 결함은 지금까지 18건(닫힘 16, 열림 2)입니다.

| 칸 | 뜻 |
|---|---|
| `id`, `title` | 번호, 제목 |
| `rules` | 근거 룰. 첫 번째가 중심이고 나머지는 함께 확인. `SEC-`와 `UI-`로 시작하는 것은 설계서 6절의 항목 |
| `priority` | P1은 칩·승자·카드 노출·멈춤, P2는 진행 순서나 조작, P3은 표시 |
| `runsOn` | 돌리는 곳. `engine`(엔진), `server`(서버), `screen`(화면). 둘 이상이면 모두에서 봄 |
| `features` | 확인하는 기능 번호(설계서의 1~24) |
| `preconditions` | 사전 조건 |
| `scenario`, `scenarioNote` | 시나리오 파일(없으면 `null`)과 쓰는 방법 |
| `steps` | 절차 |
| `expected.text` | 사람이 읽는 기대 결과 |
| `expected.check` | 프로그램이 비교할 값. **적힌 칸만 비교** |
| `author`, `leoReview` | 만든 사람, Leo의 검수 결과(`채택`, `수정`, `삭제`) |

`expected.check`의 `attempts`, `marks`, `hands`는 형식 문서 5절의 재생 기록과 이름이 같습니다. `hands`는 `number`가 같은 핸드끼리 비교하고, `winners`는 순서와 상관없이 비교합니다. 그 밖의 칸은 다음과 같습니다.

| 칸 | 뜻 |
|---|---|
| `ui` | 화면에서 읽거나 조작해 확인할 값. 시나리오의 `marks`에는 나오지 않음 |
| `leaks` | 통신과 로그에서 찾은 남의 손패, 덱, 나오지 않은 보드의 수 |
| `http` | 응답 코드 |

실행 결과(Pass, Fail 등)는 케이스 파일에 적지 않고 실행 기록에 따로 남깁니다.

## 돌리는 법

PR마다 CI의 작업 두 개가 아래를 돌립니다. 하나라도 다르거나 빠지면 실패하고, 다시 시도해 통과시키지 않습니다.

| 작업 | 하는 일 |
|---|---|
| 엔진 QA | `engine` 케이스 31개를 재생해 기대값과 비교. 무작위 핸드 10,000개를 룰북만 보고 만든 계산기 두 개와 비교 |
| 브라우저 QA | Docker로 켠 게임에서 브라우저(Chromium) 세 개가 화면의 버튼만 눌러 한 판을 끝까지 진행. 화면을 서버의 핸드 기록과 비교하고, 그 기록을 계산기로 다시 계산해 비교 |

서버와 화면에서 돌리는 나머지 케이스 20개는 CI에 없습니다. 결과는 `runs/`에 묶음별로 남깁니다. 무작위 핸드는 시드와 작업자 수가 모두 같아야 같은 핸드가 나옵니다. 브라우저 테스트의 시드는 누르는 버튼만 정하고, 카드는 서버의 난수라 매번 다릅니다.

직접 돌릴 때는 저장소 맨 위에서 실행합니다. Java 21, sbt, Python 3이 필요하고, 브라우저 쪽에는 Docker, Node 26, pnpm 10도 필요합니다.

```bash
W=$(mktemp -d)    # 결과를 둘 새 폴더

# 엔진 케이스
qa/tools/setup.sh . "$W/work"
qa/tools/run_cases.sh . "$PWD/qa" "$W/cases"
python3 qa/tools/compare.py qa "$W/cases" --expect 31

# 무작위 핸드
python3 qa/tools/fuzz.py --hands 10000 --seed 20261225 --workers 4 --cp "@$W/work/classpath.txt" --out "$W/fuzz"

# 브라우저 한 판. 8080 포트를 씀
POKER_HAND_PAUSE_MS=3500 docker compose up -d --wait
(cd qa/e2e && pnpm install --frozen-lockfile && pnpm exec playwright install chromium && E2E_RECORD="$W/record.jsonl" pnpm exec playwright test)
python3 qa/tools/verify_records.py "$W/record.jsonl"
docker compose down
```

비교가 틀린 값을 잡는지는 기대값 하나를 바꿔 봅니다. 케이스 파일은 바뀌지 않고, 실패로 끝나야 맞습니다.

```bash
python3 qa/tools/compare.py qa "$W/cases" --set R12-01 hands/0/refunds/0/amount 701
```

## 알아 둘 것

- **핸드 기록을 분석하기 전에 방을 모두 엽니다.** 서버를 다시 켠 뒤 아무도 열지 않은 방의 핸드 기록은 비어 있을 수 있습니다.
- **구현과 검증의 분리:** 구현한 세션의 기록을 검사했고, 케이스 파일을 연 흔적은 없었습니다. 다만 묶음 A 때 테스트 설계의 작업 기록([02-test-design.md](../docs/ai-log/02-test-design.md)) 앞부분 30줄을 읽은 적이 있습니다. 그 뒤로는 읽지 못하게 했습니다.
