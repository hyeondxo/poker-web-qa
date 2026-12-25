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
./setup.sh <저장소> <작업>          # 엔진만
./setup.sh <저장소> <작업> server   # 서버를 켤 때 쓰는 <작업>/server.args도 만듦
```

jar의 목록과 버전은 `classpath.sh`가 sbt에 물어봅니다. 컴퓨터마다 다른 경로는 적혀 있지 않습니다. Coursier 캐시는 `COURSIER_CACHE`, macOS의 기본 위치, `${XDG_CACHE_HOME:-~/.cache}/coursier/v1` 순서로 찾습니다. macOS의 빈 폴더에서 처음부터 돌려 확인했고, **Linux에서는 돌려 보지 않았습니다.**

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

여기부터는 Docker, Node.js 22 이상, pnpm이 필요합니다. `<저장소>`에서 `docker compose -f compose.dev.yaml up -d --wait`로 Cassandra를 먼저 켭니다. **켜 둔 자기 서버에만 돌립니다.**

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

`server.sh`의 Java 인자 파일은 `./setup.sh <저장소> <작업> server`로 만듭니다. 끌 때는 이 스크립트로 켠 서버만 끕니다.

```bash
./server.sh start 8082 0 0 <작업>/server.log <작업>/server.args     # 포트, 핸드 사이 ms, 봇 지연
node api/play.mjs http://127.0.0.1:8082 40 3 0 random 11 <작업>/play.jsonl
python3 verify_records.py <작업>/play.jsonl
node api/rooms_bad.mjs http://127.0.0.1:8082
node api/restart.mjs "$PWD/server.sh" 8083 <작업>/server-8083.log <작업>/server.args <작업>/restart.jsonl
node api/recover.mjs http://127.0.0.1:8082 <저장소>/compose.dev.yaml pause 20 90
node api/cases_sec.mjs http://127.0.0.1:8082 <기록 폴더>
node api/recover_each.mjs http://127.0.0.1:8082 <저장소>/compose.dev.yaml pause 14
node api/shapes.mjs events <작업>/play.jsonl
node api/shapes.mjs outage http://127.0.0.1:8082 <저장소>/compose.dev.yaml
node api/handlog_init.mjs http://127.0.0.1:8082 <저장소>/compose.dev.yaml first 60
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

# 온라인 룰, 테스트 모드, Docker(묶음 C)

`<테스트>`는 `POKER_TEST_CONFIG=<저장소>/server/test-mode.conf`로 켠 서버, `<일반>`은 기본 설정의 서버 주소입니다. 화면까지 같은 주소에서 내려면 빌드한 화면 폴더를 `POKER_WEB_DIR`로 줍니다. **Docker로 켠 게임은 다른 기기에도 열리므로 테스트 모드를 켜지 않습니다.** `compose.yaml`과 `compose.dev.yaml`은 같은 볼륨을 쓰므로 하나를 내린 뒤 다른 하나를 켭니다.

```bash
node api/online_rules.mjs <테스트> <작업>/online.json            # 48줄, 시계를 움직여 봄. --break는 틀린 기대값을 잡는지 확인
node api/realtime.mjs <일반> <작업>/realtime.json                # 12줄, 실제 시간. 약 95초
node api/timeout_exact.mjs <일반> 30                             # 시간 초과가 일어나는 때
node api/exposure.mjs closed <일반>                              # /api/test 아래의 336개 요청
node api/exposure.mjs scenario <테스트> <SEC-01 시나리오>         # 남의 손패, 덱, 토큰
node api/bots_long.mjs <일반> 1 20 5 10 <작업>/long.jsonl         # 봇 판이 끝나는지
python3 engine_vs_server.py <테스트> @<작업>/classpath.txt <qa> 400
node api/export_games.mjs <일반> 6 1 <작업>/games.jsonl
python3 export_compare.py <작업>/games.jsonl <작업>/server.args @<작업>/classpath.txt <테스트> <작업>/exported
node api/bench_parallel.mjs <테스트> 48                          # 서버를 막 켠 뒤에
BASE=<일반> node <이 폴더>/api/handlog_partial.mjs               # 저장소 맨 위에서. 지연을 0으로 켠 서버
cd e2e
./run.sh <테스트> <작업> online online
./run.sh <테스트> <작업> scene mobile-scene                      # 휴대폰 너비의 겹침
./run.sh <일반> <작업> mobile mobile.spec
./run.sh <지연 0의 서버> <작업> skipped skipped-log
QA_REPO=<저장소> E2E_WORKERS=1 ./run.sh <일반> <작업> lost lost-action       # Cassandra를 멈춤
QA_REPO=<저장소> E2E_WORKERS=1 ./run.sh http://localhost:8080 <작업> restart docker-restart   # Docker 게임을 두 번 껐다 켬
QR_NAME=default ./run.sh http://localhost:8080 <작업> invite invite && python3 ../qr_check.py localhost:8080 <작업>/qr-default-*.png   # opencv-python-headless가 필요함
```

# 재확인에 더한 것

```bash
node api/pots_check.mjs scenes <테스트>                                         # 정한 장면의 팟과 분배
node api/pots_check.mjs live <지연 0의 서버> 40 11 <작업>/pots.jsonl && python3 verify_records.py <작업>/pots.jsonl
node api/handlog_outage.mjs <지연 0의 서버> <저장소>/compose.dev.yaml 8         # 저장소를 8초 멈춤. 0이면 멈추지 않음(비교)
node api/handlog_outage.mjs <지연 0의 서버> <저장소>/compose.dev.yaml 0 150     # 판 150개. 기록이 버려지는지
SERVER_ARGS=<작업>/server.args node api/handlog_restart.mjs "$PWD/server.sh" 8086 <작업>/restart.log <저장소>/compose.dev.yaml none stop 0 0 30 6
cd e2e
./run.sh <테스트> <작업> overlap overlap                                        # 겹침. SIZES=1366x650,1280x720 으로 창 크기를 바꿈
./run.sh <일반> <작업> low low-window                                           # 봇과 시작한 보통 게임의 낮은 창
```

`handlog_restart.mjs`의 인자는 저장소를 멈출지(`pause`, `none`), 끄는 방법(`stop`, `kill`), 핸드 사이 ms, 봇 지연, 판 수, 끄기 전 초입니다.

## 핸드 기록이 다시 채워지는지(두 번째 재확인)

`api/handlog_fill.mjs`는 서버를 스스로 켜고 끕니다. 화면이 받은 상태와 사건을 기록과 하나씩 비교하고, 채운 핸드와 바로 쓴 핸드를 저장된 시각으로 나눠 셉니다. 메모리를 재는 데 `jcmd`(JDK), `lsof`, `ps`가 필요합니다.

```bash
export SERVER_ARGS=<작업>/server.args; F="node api/handlog_fill.mjs $PWD/server.sh 8086 <작업>/fill.log <저장소>/compose.dev.yaml"
$F full 150 <작업>/fill.jsonl && python3 verify_records.py <작업>/fill.jsonl   # 판 150개를 끝까지. 채워지는 시간, 속도, 메모리
$F restart:none:stop 150 <작업>/r1.jsonl        # 저장소 정상(none)이나 멈춤(pause), 정상 종료(stop)나 강제 종료(kill)
$F restart:none:kill:again 150 <작업>/r2.jsonl  # 채우는 중에 한 번 더 끔
$F leave 150 <작업>/r3.jsonl                    # 방의 반만 다시 엶
```

`BREAK=1`을 주면 기록 하나를 틀리게 바꿔 비교가 잡는지 봅니다. 위 명령을 zsh에서 돌리면 `$F` 대신 `${=F}`로 씁니다.

## CI에서 쓸 때

- 엔진 케이스 비교: `setup.sh`, `run_cases.sh`, `compare.py`. JDK 21, sbt, Python 3이 필요합니다.
- 무작위 핸드: `setup.sh`, `fuzz.py`. 위와 같습니다.
- 브라우저 한 판: `e2e/run.sh <주소> <결과 폴더> three full-game --grep "3명"`과 `verify_records.py`. 켜 둔 게임의 주소, Node.js 22 이상, pnpm, Playwright의 브라우저가 필요합니다.

`compare.py`, `fuzz.py`, `verify_records.py`, `run.sh`는 다른 것이 하나라도 있으면 0이 아닌 종료 코드로 끝납니다.

# 통합 QA의 준비물

`e2e`에서 `pnpm install --frozen-lockfile`과 `pnpm exec playwright install chromium webkit`을 먼저 합니다. `<manual>`은 이 폴더 옆의 `manual/`입니다.

| 파일 | 하는 일 |
|---|---|
| `steps.mjs` | 주요 10개의 순서와 화면에서 확인할 값. `<manual>/cases.md`를 만듦 |
| `walk.mjs` | 같은 자료로 화면에서 그대로 눌러 봄. 순서표에 적힌 단추 이름과 화면이 다르면 실패 |
| `verdict.py`, `verdict-template.html` | 판정 표를 만듦. `ai-results.json`은 표에 넣는 AI의 결과 |
| `verdict_check.mjs` | 판정 표를 `file://`로 열어 저장, 복사, 불러오기를 확인. 클립보드의 내용이 바뀜 |
| `lost_click.mjs` | 결함 11의 재현 |
| `chi2.py` | 카이제곱 분포의 기준값과 검정력 |

```bash
node steps.mjs <manual>
(cd <저장소> && bash <manual>/start.sh) > <작업>/links.txt          # 링크에 토큰이 있으므로 올리지 않음
PACE=4000 node walk.mjs <작업>/links.txt <결과 폴더> chromium

# 판정 표의 AI 결과를 새 결과로 바꾸기. 이미 고른 것은 브라우저에 남음
python3 verdict.py import <results.md> "<표가 있는 절의 제목>" <커밋> <증거의 앞 경로> ai-results.json
python3 verdict.py note ai-results.json "<덧붙일 글>" R08-02 UI-01
python3 verdict.py build <저장소>/qa ai-results.json <manual>/verdict.html
node verdict_check.mjs <manual>/verdict.html <저장소>/qa ai-results.json <작업>
```

# 통합 QA의 측정

기준은 이 폴더 옆의 `criteria.md`입니다. `<Docker>`는 기본 설정으로 켠 게임(`http://127.0.0.1:8080`), `<테스트>`는 봇 지연과 핸드 사이를 0으로 켠 테스트 모드의 서버입니다.

| 파일 | 하는 일 |
|---|---|
| `load/load.mjs` | 테이블 여러 개에 봇이 접속해 행동하고, 행동마다 새 상태가 올 때까지의 시간과 오류를 잼 |
| `load/slow_proxy.mjs` | 도구의 확인. 응답을 늦추거나 버리거나 연결을 끊는 중계 |
| `api/security.mjs` | 통신, 주소의 응답, 서버 로그, 화면 파일의 노출과 `rooms_bad.mjs`에 없는 잘못된 요청. 심어 둔 값을 잡는지도 봄 |
| `ShuffleStats.java` | 서버가 덱을 만드는 함수를 불러 카드와 위치의 횟수를 셈. `naive`는 일부러 틀린 셔플 |
| `api/bot_games.mjs`, `analyze_games.py` | 봇만 있는 판을 끝까지 돌려 기록을 모으고, 칩, 자리와 버튼에 따른 승률, 시간 초과를 셈 |

```bash
# 부하: 테이블 50개, 300초, 준비 30초, 기록을 읽기 전 60초, 시드 52
node load/load.mjs <Docker> 50 300 <작업>/load 30 60 52 && python3 verify_records.py <작업>/load/records.jsonl
# 보안: 테이블 8개, 75초
node api/security.mjs <Docker> 8 75 "docker compose -p poker-web-qa logs --no-color app" <작업>/security.json
node api/rooms_bad.mjs <Docker>; node api/exposure.mjs closed <Docker>
# 셔플: setup.sh <저장소> <작업> server 뒤에
java @<작업>/shuffle.args ShuffleStats game 1000000 2771.72 <작업>/shuffle.csv
java @<작업>/shuffle.args ShuffleStats naive 1000000 2771.72 <작업>/shuffle-naive.csv
# 봇 판: 3,000판, 동시에 40판, 레벨 1초, 파일 12개
node api/bot_games.mjs <테스트> 3000 40 1 <작업>/bots 12
python3 analyze_games.py 16.75 <작업>/bots.json <작업>/bots-*.jsonl
```
