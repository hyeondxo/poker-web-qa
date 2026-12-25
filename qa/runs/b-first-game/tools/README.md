# 검증 프로그램

저장소 밖에서 컴파일된 엔진을 불러 확인하는 프로그램입니다. 저장소의 빌드 파일은 고치지 않습니다. Python 3, JDK 21, sbt가 필요하고, 족보 대조에는 Node.js와 pnpm도 필요합니다.

아래에서 `<저장소>`는 저장소 맨 위, `<작업>`은 결과를 둘 빈 폴더, `<qa>`는 `cases/`와 `scenarios/`가 있는 폴더입니다. 명령은 이 폴더에서 실행합니다.

| 파일 | 하는 일 |
|---|---|
| `setup.sh` | 엔진과 아래의 Java 프로그램을 컴파일하고 classpath를 적어 둠 |
| `run_cases.sh` | `engine` 케이스를 저장소의 재생 명령으로 모두 재생 |
| `compare.py` | 재생 기록과 케이스의 기대값을 비교. `--target server`, `--target screen`으로 다음 묶음에서도 씀 |
| `fuzz.py` | 무작위 핸드를 만들어 엔진과 계산기 두 개를 비교 |
| `classify.py` | `fuzz.py`가 찾은 차이를 종류별로 셈 |
| `format_probe.py` | 시나리오 형식 문서의 경계를 하나씩 확인 |
| `calc_a.py`, `calc_b.py` | 룰북만 보고 따로 만든 계산기 두 개 |
| `ReplayBatch.java` | JVM 하나에서 시나리오 여러 개를 재생 |
| `Exhaustive.java` | 7장 조합 전수 |
| `PairSample.java`, `pair_compare.ts`, `pair_compare.sh` | 표본 쌍의 승패를 엔진과 `oracle/`로 구해 비교 |

## 준비

```bash
./setup.sh <저장소> <작업>
```

macOS가 아니면 Coursier 캐시 폴더를 세 번째 인자로 넣습니다.

## 케이스

```bash
./run_cases.sh <저장소> <qa> <작업>/cases
python3 compare.py <qa> <작업>/cases --json <작업>/cases-result.json
```

비교 프로그램이 틀린 값을 잡는지 볼 때는 기대값 하나를 바꿔 돌립니다. 케이스 파일은 바뀌지 않습니다.

```bash
python3 compare.py <qa> <작업>/cases --set R12-01 hands/0/refunds/0/amount 701
```

서버와 화면의 기록은 형식 문서 5절의 모양으로 `<케이스 번호>.json`에 저장합니다. `ui`, `leaks`, `http`는 기록의 맨 위에 같은 이름으로 넣습니다.

## 무작위 핸드

```bash
python3 fuzz.py --hands 100000 --seed 20261225 --workers 12 --cp @<작업>/classpath.txt --out <작업>/fuzz
python3 classify.py <작업>/fuzz/failures.json
```

같은 핸드를 다시 만들려면 `--hands`, `--seed`, `--workers`가 모두 같아야 합니다. 차이가 난 시나리오는 `failures.json`에 남습니다.

## 족보

```bash
java @<작업>/java.args Exhaustive
java @<작업>/java.args PairSample 1000000 20261225 <작업>/pairs.txt
./pair_compare.sh <저장소> <작업> <작업>/pairs.txt
```

## 형식 문서의 경계

```bash
python3 format_probe.py @<작업>/classpath.txt
```

# 서버와 화면

여기부터는 Docker, Node.js 22 이상, pnpm이 필요합니다. `<저장소>`에서 `docker compose up -d --wait`로 Cassandra를 먼저 켭니다. **켜 둔 자기 서버에만 돌립니다.**

| 파일 | 하는 일 |
|---|---|
| `server.sh` | 서버를 정해진 포트와 빠르기로 켜고 끔 |
| `api/client.mjs` | HTTP와 WebSocket으로 방을 만들고 행동하는 도구 |
| `api/play.mjs` | 무작위로 토너먼트를 끝까지 진행하며 노출, 칩 합, 멈춤을 확인하고 기록을 남김 |
| `verify_records.py` | `play.mjs`와 화면 테스트가 남긴 기록을 계산기 A로 다시 진행해 비교 |
| `api/rooms_bad.mjs` | 방의 규칙과 잘못된 요청 |
| `api/restart.mjs` | 여섯 장면에서 서버를 끄고 켜 상태를 비교 |
| `api/outage.mjs`, `api/recover.mjs` | Cassandra를 멈춘 채 행동했을 때의 처리, 돌아오는 데 걸리는 시간 |
| `api/cases_sec.mjs` | SEC-02~05를 서버에서 실행 |
| `api/recover_each.mjs` | 재확인: 방 만들기, 조회, 진행 중인 판, 열린 WebSocket이 돌아온 시간을 따로 잼 |
| `api/shapes.mjs` | 재확인: 사건과 500 응답의 모양을 문서와 비교 |
| `api/handlog_init.mjs` | 핸드 기록의 첫 사용이 실패한 뒤의 동작. 서버를 막 켠 뒤에 돌림 |
| `e2e/full-game.spec.ts` | 브라우저 세 개로 한 판, 사람 2명과 봇 4명 |
| `e2e/ui-checks.spec.ts` | 금액, 단축키, 자리, 색, 새로고침, 초대 링크 |
| `e2e/recheck.spec.ts` | 재확인: 닉네임 44가지, 결과를 보여 주는 시간. 기본 설정의 서버에서 돌림 |

`server.sh`의 Java 인자 파일은 `sbt server/run`으로 켠 서버의 실행 명령에 나오는 `@` 뒤의 파일을 복사한 것입니다(`ps -o command -p $(lsof -ti tcp:8080 -sTCP:LISTEN)`). sbt를 끄면 안의 jar가 지워지므로 `target/bg-jobs`도 복사하고 경로를 바꿔 씁니다.

```bash
./server.sh start 8082 0 0 <작업>/server.log <작업>/server.args     # 포트, 핸드 사이 ms, 봇 지연
node api/play.mjs http://127.0.0.1:8082 40 3 0 random 11 <작업>/play.jsonl
python3 verify_records.py <작업>/play.jsonl
node api/rooms_bad.mjs http://127.0.0.1:8082
node api/restart.mjs "$PWD/server.sh" 8083 <작업>/server-8083.log <작업>/server.args <작업>/restart.jsonl
node api/recover.mjs http://127.0.0.1:8082 <저장소>/compose.yaml pause 20 90
node api/cases_sec.mjs http://127.0.0.1:8082 <기록 폴더>
node api/recover_each.mjs http://127.0.0.1:8082 <저장소>/compose.yaml pause 14
node api/shapes.mjs events <작업>/play.jsonl
node api/shapes.mjs outage http://127.0.0.1:8082 <저장소>/compose.yaml
node api/handlog_init.mjs http://127.0.0.1:8082 <저장소>/compose.yaml first 60
python3 compare.py <qa> <기록 폴더> --target server
```

## 화면 테스트

핸드 사이 시간(`POKER_HAND_PAUSE_MS`)은 0이 아니게 켭니다. 이 값은 공개가 끝난 뒤의 시간이고 3,500보다 작으면 서버가 3,500으로 씁니다. 0이면 다음 핸드가 바로 시작돼 승자 표시를 놓칩니다. 처음 검증한 커밋(`451a22e`)에서는 공개 시간까지 포함한 값이라 3,500 이상이어야 했습니다.

```bash
cd e2e
pnpm install --frozen-lockfile
pnpm exec playwright install chromium webkit
./run.sh http://localhost:5173 <작업> three --grep "3명"     # 사람 3명, 두 브라우저에서 3회씩
./run.sh http://localhost:5173 <작업> bots --grep @bots      # 사람 2명과 봇 4명
./run.sh http://localhost:5173 <작업> ui ui-checks
python3 ../verify_records.py <작업>/three.jsonl
```

환경 변수: `E2E_BASE_URL`(화면 주소), `E2E_SEEDS`(기본 `1,2,3`), `E2E_RECORD`(기록 파일), `E2E_OUT`(실패한 화면을 둘 폴더), `E2E_WORKERS`(기본 2).
