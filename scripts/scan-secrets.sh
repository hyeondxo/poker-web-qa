#!/bin/bash
# gitleaks로 깃 전체 이력에 비밀값이 있는지 검사한다. Docker가 필요하다. CI와 로컬에서 같은 명령을 쓴다.
# gitleaks는 이력을 읽지 못해도 0으로 끝나므로, 오류가 있거나 검사한 커밋이 없으면 여기서 실패로 바꾼다.
set -eu

# v8.30.1
IMAGE=ghcr.io/gitleaks/gitleaks@sha256:c00b6bd0aeb3071cbcb79009cb16a60dd9e0a7c60e2be9ab65d25e6bc8abbb7f

# 얕은 복제에는 이력의 일부만 있다.
if [ "$(git rev-parse --is-shallow-repository)" != false ]; then
  echo '검사 실패: 얕은 복제라서 전체 이력을 볼 수 없습니다. git fetch --unshallow를 먼저 하세요.' >&2
  exit 2
fi

# 워크트리에서도 되도록 공용 .git 폴더를 읽기 전용으로 넘긴다.
GIT_COMMON="$(cd "$(git rev-parse --git-common-dir)" && pwd)"
LOG="$(mktemp)"
trap 'rm -f "$LOG"' EXIT

status=0
# --diff-merges=separate가 없으면 머지 커밋에서 새로 들어온 내용을 보지 않는다.
# 폴더 주인이 컨테이너 사용자와 달라도 git이 읽게 한다.
docker run --rm -v "$GIT_COMMON:/repo.git:ro" \
  -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0='*' \
  "$IMAGE" git --redact --no-banner --no-color --platform=none --verbose --log-opts="--all --diff-merges=separate" /repo.git \
  > "$LOG" 2>&1 || status=$?
cat "$LOG"

if [ "$status" -ne 0 ]; then
  exit "$status"
fi
if grep -qE ' ERR | FTL ' "$LOG" || ! grep -qE ' [1-9][0-9]* commits scanned' "$LOG"; then
  echo '검사 실패: gitleaks가 깃 이력을 읽지 못했습니다.' >&2
  exit 2
fi
