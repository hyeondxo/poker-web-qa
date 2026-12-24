#!/bin/bash
# scripts/scan-secrets.sh의 테스트. 임시 git 저장소만 쓴다. Docker가 필요하다.
set -u

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE GIT_PREFIX
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=tester GIT_AUTHOR_EMAIL=tester@example.com
export GIT_COMMITTER_NAME=tester GIT_COMMITTER_EMAIL=tester@example.com

FAILED=0

# 이 파일이 gitleaks에 걸리지 않도록 가짜 토큰은 실행할 때 이어 붙인다.
fake_token() {
  printf 'gh%s_%s\n' p "$(echo fake | git hash-object --stdin | cut -c1-36)"
}

new_repo() {
  REPO="$(mktemp -d "$TMP/repo.XXXXXX")"
  cd "$REPO" || exit 1
  git init -q
  git checkout -q -b main
  echo clean > README.md
  commit_all first
}

commit_all() {
  git add -A && git commit -q -m "$1"
}

# expect <이름> <종료 코드> <출력에 있어야 하는 글>
expect() {
  local out code
  out="$("$ROOT/scripts/scan-secrets.sh" 2>&1)"
  code=$?
  if [ "$code" -eq "$2" ] && printf '%s' "$out" | grep -qF -- "$3"; then
    echo "ok   - $1"
  else
    FAILED=$((FAILED + 1))
    echo "FAIL - $1: 종료 코드 $code (기대 $2)"
    printf '%s\n' "$out" | sed 's/^/       | /'
  fi
}

new_repo
expect '깨끗한 저장소는 통과한다' 0 'no leaks found'

new_repo
fake_token > key.txt
commit_all add
git rm -q key.txt
git commit -q -m remove
expect '넣었다가 지운 토큰이 있으면 실패한다' 1 'github-pat'

new_repo
git checkout -q -b side
echo side > side.txt
commit_all side
git checkout -q main
echo main > main.txt
commit_all main
git merge -q --no-commit side > /dev/null 2>&1
fake_token > key.txt
commit_all merge
expect '머지 커밋에서 새로 넣은 토큰이 있으면 실패한다' 1 'github-pat'

new_repo
fake_token > key.txt
commit_all add
git rm -q key.txt
git commit -q -m remove
git clone -q --depth 1 "file://$REPO" "$TMP/shallow"
cd "$TMP/shallow" || exit 1
expect '얕은 복제는 실패한다' 2 '얕은 복제'

REPO="$(mktemp -d "$TMP/repo.XXXXXX")"
cd "$REPO" || exit 1
git init -q
expect '검사한 커밋이 없으면 실패한다' 2 '읽지 못했습니다'

echo
echo "실패 $FAILED"
[ "$FAILED" -eq 0 ]
