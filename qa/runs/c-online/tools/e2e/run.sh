#!/bin/sh
# 사용법: run.sh <화면 주소> <결과 폴더> <기록 이름> [playwright 인자...]
set -u
export E2E_BASE_URL=$1 E2E_OUT=$2/$3-out E2E_RECORD=$2/$3.jsonl; log=$2/$3.log; shift 3
rm -f "$E2E_RECORD"; cd "$(dirname "$0")"; pnpm exec playwright test "$@" > "$log" 2>&1; code=$?; echo "exit $code"; cut -c1-700 "$log" | tail -40; exit $code
