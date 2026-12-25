#!/bin/sh
# 저장소의 재생 명령(scenario/run)으로 engine 케이스를 모두 재생한다. sbt는 한 번만 띄운다.
# 사용법: run_cases.sh <저장소> <qa 폴더> <기록 폴더>
set -eu
repo=$1; qa=$2; mkdir -p "$3"; out=$(cd "$3" && pwd)
rm -f "$out"/*.json
python3 - "$qa" "$out" > "$out/commands.txt" <<'P'
import glob, json, os, sys
qa, out = sys.argv[1:]
for f in sorted(glob.glob(qa + '/cases/*.json')):
    c = json.load(open(f))
    if 'engine' in c['runsOn'] and c['scenario']:
        print(f"scenario/run {os.path.abspath(qa)}/scenarios/{os.path.basename(c['scenario'])} {out}/{c['id']}.json")
P
cd "$repo"
# 한 케이스가 오류로 끝나면 sbt가 멈추고, 그 뒤의 케이스는 기록이 없어 비교에서 실패로 나온다.
set --
while read -r line; do set -- "$@" "$line"; done < "$out/commands.txt"
[ $# -gt 0 ] || { echo "재생할 케이스가 없습니다"; exit 1; }   # 인자 없는 sbt는 대화형으로 멈춘다
sbt "$@"
