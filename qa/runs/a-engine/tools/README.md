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
