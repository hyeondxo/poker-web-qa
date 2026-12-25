#!/bin/sh
# 저장소의 oracle 폴더를 작업 폴더로 복사해 의존성을 받고, 엔진이 쓴 쌍의 결과를 비교한다.
# 사용법: pair_compare.sh <저장소> <작업 폴더> <PairSample의 출력 파일>
set -eu
tools=$(cd "$(dirname "$0")" && pwd); pairs=$(cd "$(dirname "$3")" && pwd)/$(basename "$3")
[ -d "$2/oracle" ] || cp -R "$1/oracle" "$2/oracle"
cp "$tools/pair_compare.ts" "$2/oracle/"; cd "$2/oracle"
pnpm install --frozen-lockfile > ../pnpm.log 2>&1
node_modules/.pnpm/esbuild@*/node_modules/esbuild/bin/esbuild pair_compare.ts --bundle --platform=node --format=esm --outfile=pair_compare.mjs \
  --alias:@poker/hand-evaluator=./packages/hand-evaluator/src/index.ts --alias:@poker/shared=./packages/shared/src/index.ts --log-level=warning
node pair_compare.mjs "$pairs"
