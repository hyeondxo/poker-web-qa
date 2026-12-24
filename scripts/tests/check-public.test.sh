#!/bin/bash
# scripts/check-public.sh와 .githooks/pre-push의 테스트.
# 가짜 금지어 목록과 임시 git 저장소만 쓴다. macOS 기본 bash 3.2에서 돈다.
set -u

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# 이 컴퓨터의 git 설정과 바깥 저장소의 영향을 받지 않게 한다.
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE GIT_PREFIX
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=tester GIT_AUTHOR_EMAIL=tester@example.com
export GIT_COMMITTER_NAME=tester GIT_COMMITTER_EMAIL=tester@example.com

ZERO=0000000000000000000000000000000000000000
PASSED=0
FAILED=0
REPO=
OUT=
CODE=

# 원격에 첫 커밋이 올라가 있는 저장소를 새로 만들고 그 안으로 들어간다.
new_repo() {
  REPO="$(mktemp -d "$TMP/repo.XXXXXX")"
  cd "$REPO" || exit 1
  git init -q
  git checkout -q -b main
  mkdir -p scripts .githooks
  cp "$ROOT/scripts/check-public.sh" scripts/ 2>/dev/null
  cp "$ROOT/.githooks/pre-push" .githooks/ 2>/dev/null
  echo '안녕하세요' > README.md
  commit_all '첫 커밋'
  git update-ref refs/remotes/origin/main HEAD
  printf '# 주석\n\n금지고래\nsecret-?whale\n비밀(사자|호랑이)\n' > "$TMP/denylist.txt"
  export PUBLIC_DENYLIST="$TMP/denylist.txt"
}

commit_all() {
  git add -A && git commit -q -m "$1"
}

run_check() {
  OUT="$(/bin/bash scripts/check-public.sh "$@" 2>&1 </dev/null)"
  CODE=$?
}

# git이 pre-push에 넘기는 인자와 표준 입력을 흉내 낸다.
run_hook() {
  OUT="$(printf '%s\n' "$1" | .githooks/pre-push origin https://example.com/repo.git 2>&1)"
  CODE=$?
}

pass() { PASSED=$((PASSED + 1)); echo "ok   - $1"; }
fail() {
  FAILED=$((FAILED + 1))
  echo "FAIL - $1: $2"
  printf '%s\n' "$OUT" | sed 's/^/       | /'
}

# expect <이름> <종료 코드> [출력에 있어야 하는 글]
# 어떤 경우에도 걸린 말과 목록의 내용은 출력에 없어야 한다.
expect() {
  if [ "$CODE" -ne "$2" ]; then
    fail "$1" "종료 코드 $2 대신 $CODE"
  elif printf '%s' "$OUT" | grep -qiE '고래|whale|사자|호랑이'; then
    fail "$1" '걸린 말이나 목록의 내용이 출력됨'
  elif [ $# -ge 3 ] && ! printf '%s' "$OUT" | grep -qF -- "$3"; then
    fail "$1" "출력에 '$3'이 없음"
  else
    pass "$1"
  fi
}

# --- 문제없음 ---
new_repo
echo '깨끗한 글' > clean.txt
commit_all '깨끗한 커밋'
run_check
expect '문제가 없으면 통과한다' 0

# --- 파일 내용 ---
new_repo
printf '첫 줄\n여기 금지고래 있음\n' > tracked.txt
git add tracked.txt
run_check
expect '추적 중인 파일의 내용을 줄 번호와 함께 잡는다' 1 'tracked.txt:2'

new_repo
printf '\n\nSECRETWHALE\n' > new.txt
run_check
expect '새로 추가할 파일을 대소문자 구분 없이 잡는다' 1 'new.txt:3'

new_repo
echo '비밀호랑이' > '한글 이름.txt'
run_check
expect '한글과 빈칸이 든 이름의 파일도 검사한다' 1 '한글 이름.txt:1'

new_repo
printf '\377\376\000\001 secret-whale \377\n' > image.png
run_check
expect '바이너리 파일의 내용도 잡는다' 1 'image.png:1'

new_repo
printf '\377\376\000\001 금지고래 \377\n' > image.png
run_check
expect '바이너리 파일의 한글도 잡는다' 1 'image.png:1'

new_repo
echo '금지고래' > staged.txt
git add staged.txt
echo '고친 글' > staged.txt
run_check
expect '스테이지에만 남은 내용도 잡는다' 1 'staged.txt:1'

new_repo
ln -s /tmp/secret-whale link
run_check
expect '심볼릭 링크가 가리키는 경로도 잡는다' 1 'link:1'

new_repo
echo 'ignored.txt' > .gitignore
echo '금지고래' > ignored.txt
run_check
expect '무시하는 파일은 검사하지 않는다' 0

# --- 파일 이름 ---
new_repo
mkdir -p docs
echo '내용은 깨끗함' > docs/금지고래.txt
run_check
expect '파일 이름을 잡고 걸린 부분은 가린다' 1 'docs/***'

new_repo
mkdir -p docs/secret-whale
echo '비밀사자' > docs/secret-whale/a.txt
run_check
expect '이름과 내용이 모두 걸려도 이름을 가린다' 1 'docs/***/a.txt:1'

# --- 커밋 ---
new_repo
git commit -q --allow-empty -m '제목은 깨끗함' -m '본문에 금지고래'
SHORT="$(git rev-parse --short=12 HEAD)"
run_check
expect '커밋 메시지를 줄 번호와 함께 잡는다' 1 "커밋 $SHORT 메시지:3"

new_repo
GIT_AUTHOR_EMAIL=me@secret-whale.com git commit -q --allow-empty -m '깨끗함'
run_check
expect '커밋 작성자를 잡는다' 1 '작성자'

new_repo
echo '금지고래' > middle.txt
commit_all '넣음'
SHORT="$(git rev-parse --short=12 HEAD)"
git rm -q middle.txt
git commit -q -m '지움'
run_check
expect '중간 커밋에 넣었다가 지운 말을 잡는다' 1 "커밋 $SHORT middle.txt:1"

new_repo
echo '깨끗함' > secretwhale.txt
commit_all '넣음'
git rm -q secretwhale.txt
git commit -q -m '지움'
run_check
expect '중간 커밋에만 있던 파일 이름을 잡는다' 1 '***'

new_repo
git checkout -q -b side
echo '한쪽' > a.txt
commit_all '한쪽'
git checkout -q main
echo '다른 쪽' > b.txt
commit_all '다른 쪽'
git merge -q --no-commit side > /dev/null 2>&1
echo '금지고래' > merged.txt
commit_all '합침'
git rm -q merged.txt
git commit -q -m '지움'
run_check
expect '머지 커밋에서 새로 넣은 말을 잡는다' 1 'merged.txt:1'

new_repo
echo '금지고래' > old.txt
commit_all '이미 올라간 커밋'
git rm -q old.txt
git commit -q -m '지움'
git update-ref refs/remotes/origin/main HEAD
run_check
expect '이미 원격에 있는 커밋은 다시 보지 않는다' 0

# --- 목록의 문제는 통과가 아니라 실패다 ---
new_repo
export PUBLIC_DENYLIST="$TMP/no-such-file"
run_check
expect '목록이 없으면 실패한다' 2

new_repo
: > "$PUBLIC_DENYLIST"
run_check
expect '목록이 비었으면 실패한다' 2

new_repo
printf '# 주석만\n   \n\n' > "$PUBLIC_DENYLIST"
run_check
expect '주석과 빈 줄뿐이면 실패한다' 2

new_repo
printf '금지고래\nwhale(\n' > "$PUBLIC_DENYLIST"
run_check
expect '정규식이 잘못되면 목록의 줄 번호만 알리고 실패한다' 2 '2번째 줄'

new_repo
printf '(고래)?\n' > "$PUBLIC_DENYLIST"
run_check
expect '빈 글에도 걸리는 정규식은 실패한다' 2 '1번째 줄'

new_repo
printf '금지고래\r\n' > "$PUBLIC_DENYLIST"
echo '금지고래' > a.txt
run_check
expect '윈도우 줄바꿈 목록도 제대로 읽는다' 1 'a.txt:1'

new_repo
export HOME="$TMP/home"
mkdir -p "$HOME/.config/poker-web-qa"
cp "$PUBLIC_DENYLIST" "$HOME/.config/poker-web-qa/denylist.txt"
unset PUBLIC_DENYLIST
echo '금지고래' > a.txt
run_check
expect '환경 변수가 없으면 기본 위치의 목록을 쓴다' 1 'a.txt:1'

# --- pre-push 훅 ---
new_repo
echo '깨끗함' > a.txt
commit_all '깨끗함'
run_hook "refs/heads/main $(git rev-parse HEAD) refs/heads/main $(git rev-parse HEAD~1)"
expect '훅: 문제가 없으면 통과한다' 0

new_repo
git checkout -q -b other
echo '금지고래' > a.txt
commit_all '다른 브랜치'
BAD="$(git rev-parse HEAD)"
git checkout -q main
run_hook "refs/heads/other $BAD refs/heads/other $ZERO"
expect '훅: 지금 브랜치가 아니어도 올리는 커밋을 검사한다' 1 'a.txt:1'

new_repo
run_hook "(delete) $ZERO refs/heads/old $(git rev-parse HEAD)"
expect '훅: 원격 브랜치를 지울 때는 커밋을 보지 않는다' 0

# --- 문자 인코딩 ---
# encode <인코딩> <글>: 글을 다른 인코딩의 바이트로 바꾼다. NFD는 자모가 분리된 UTF-8이다.
encode() {
  perl -MEncode -MUnicode::Normalize -e '
    my ($encoding, $text) = @ARGV;
    $text = decode("UTF-8", $text);
    print $encoding eq "NFD" ? encode("UTF-8", NFD($text)) : encode($encoding, $text);
  ' "$1" "$2"
}

# 이름이 $1이고 내용이 깨끗한 파일을 작업 폴더를 거치지 않고 스테이지에 넣는다.
# macOS의 파일 시스템은 UTF-8이 아닌 이름을 만들 수 없다.
stage_name() {
  printf '100644 %s\t%s\0' "$(echo clean | git hash-object -w --stdin)" "$1" | git update-index -z --index-info
}

for encoding in UTF-16LE UTF-16BE EUC-KR NFD; do
  new_repo
  encode "$encoding" $'첫 줄\n금지고래\n' > a.txt
  run_check
  expect "$encoding: 파일 내용을 잡는다" 1 'a.txt:2'

  new_repo
  encode "$encoding" $'첫 줄\n금지고래\n' > a.txt
  commit_all '넣음'
  SHORT="$(git rev-parse --short=12 HEAD)"
  git rm -q a.txt
  git commit -q -m '지움'
  run_check
  expect "$encoding: 중간 커밋을 잡는다" 1 "커밋 $SHORT a.txt:2"

  new_repo
  mkdir docs
  stage_name "docs/$(encode "$encoding" '금지고래')"
  run_check
  expect "$encoding: 파일 이름을 잡고 가린다" 1 'docs/***'

  # git commit은 NUL이 든 메시지를 받지 않으므로 커밋 객체를 직접 만든다.
  new_repo
  {
    git cat-file commit HEAD | sed '/^$/q'
    encode "$encoding" $'제목\n금지고래\n'
  } > "$TMP/commit"
  git update-ref HEAD "$(git hash-object -t commit -w --literally "$TMP/commit")"
  SHORT="$(git rev-parse --short=12 HEAD)"
  run_check
  expect "$encoding: 커밋 메시지를 잡는다" 1 "커밋 $SHORT 메시지:2"

  new_repo
  encode "$encoding" $'깨끗한 글\n고 래\n두 번째 줄, abc\n' > a.txt
  run_check
  expect "$encoding: 깨끗한 글은 통과한다" 0
done

new_repo
{ printf '\377\376'; encode UTF-16LE 'my SecretWhale key'; } > bom.txt
run_check
expect 'BOM이 있는 UTF-16 파일의 영문도 잡는다' 1 'bom.txt:1'

new_repo
cp "$ROOT/docs/design/ui-draft.png" image.png
run_check
expect '정상 그림 파일은 통과한다' 0

new_repo
encode NFD '금지고래' > "$PUBLIC_DENYLIST"
echo '금지고래' > a.txt
run_check
expect '목록이 자모가 분리된 한글이어도 잡는다' 1 'a.txt:1'

new_repo
printf '\357\273\277금지고래\n' > "$PUBLIC_DENYLIST"
echo '금지고래' > a.txt
run_check
expect '목록이 BOM으로 시작해도 첫 줄을 쓴다' 1 'a.txt:1'

new_repo
encode EUC-KR '금지고래' > "$PUBLIC_DENYLIST"
run_check
expect '목록이 UTF-8이 아니면 실패한다' 2

# --- 도구와 권한의 실패는 통과가 아니라 실패다 ---
# break_tool <도구>: 세 번째 호출(첫 파일 이름 검사)만 실패하는 가짜 도구를 PATH 앞에 둔다. 한 번의 실패도 놓치면 안 된다.
break_tool() {
  STUB="$(mktemp -d "$TMP/stub.XXXXXX")"
  cat > "$STUB/$1" <<STUB_END
#!/bin/bash
echo >> "$STUB/calls"
if [ "\$(wc -l < "$STUB/calls")" -eq 3 ]; then exit 2; fi
exec $(command -v "$1") "\$@"
STUB_END
  chmod +x "$STUB/$1"
}

for tool in cut cat sort perl grep; do
  new_repo
  echo '금지고래' > a.txt
  break_tool "$tool"
  OLD_PATH="$PATH"
  PATH="$STUB:$PATH"
  run_check
  PATH="$OLD_PATH"
  expect "${tool}이 실패하면 실패한다" 2
done

if [ "$(id -u)" -eq 0 ]; then
  echo 'skip - root는 권한이 없는 파일도 읽으므로 권한 테스트를 건너뜀'
else
  new_repo
  echo '깨끗함' > secret-whale.txt
  chmod 000 secret-whale.txt
  run_check
  expect '읽을 수 없는 파일은 이름을 가리고 실패한다' 2 '***'

  new_repo
  mkdir secret-whale
  echo '금지고래' > secret-whale/a.txt
  chmod 000 secret-whale
  run_check
  chmod 700 secret-whale
  expect '읽을 수 없는 폴더가 있으면 실패한다' 2

  new_repo
  mkdir locked
  echo '깨끗함' > locked/a.txt
  commit_all '추가'
  chmod 444 locked
  run_check
  chmod 700 locked
  expect '들어갈 수 없는 폴더의 파일을 지운 것으로 보지 않는다' 2
fi

new_repo
git update-index --add --cacheinfo "160000,$(git rev-parse HEAD),module"
git commit -q -m '하위 저장소'
SHORT="$(git rev-parse --short=12 HEAD)"
git update-index --force-remove module
git commit -q -m '지움'
LC_ALL=en_US.UTF-8 run_check
expect '읽을 수 없는 커밋 내용이 있으면 커밋 번호를 알리고 실패한다' 2 "$SHORT"

# --- 브랜치와 태그 ---
new_repo
git checkout -q -b fix/secret-whale
run_check
expect '지금 브랜치의 이름을 잡는다' 1 '브랜치 이름'

new_repo
HEAD_SHA="$(git rev-parse HEAD)"
run_hook "refs/heads/main $HEAD_SHA refs/heads/secret-whale $ZERO"
expect '훅: 원격에 생길 ref 이름을 잡는다' 1 'ref 이름'

new_repo
run_hook "refs/heads/secret-whale $(git rev-parse HEAD) refs/heads/clean $ZERO"
expect '훅: 로컬 ref 이름도 잡는다' 1 'ref 이름'

new_repo
run_hook "(delete) $ZERO refs/heads/secret-whale $(git rev-parse HEAD)"
expect '훅: 이름이 걸리는 원격 브랜치를 지울 수 있다' 0

new_repo
git tag -a v1 -m '깨끗함' -m '본문에 금지고래'
SHORT="$(git rev-parse --short=12 v1)"
run_hook "refs/tags/v1 $(git rev-parse v1) refs/tags/v1 $ZERO"
expect '훅: 주석 태그의 메시지를 잡는다' 1 "태그 $SHORT"

new_repo
git tag -a inner -m '금지고래'
git -c advice.nestedTag=false tag -a outer -m '깨끗함' inner
run_hook "refs/tags/outer $(git rev-parse outer) refs/tags/outer $ZERO"
expect '훅: 태그를 가리키는 태그도 따라가며 검사한다' 1 '태그 '

new_repo
git tag -a v1 -m '깨끗함'
run_hook "refs/tags/v1 $(git rev-parse v1) refs/tags/v1 $ZERO"
expect '훅: 깨끗한 태그는 통과한다' 0

new_repo
BLOB_SHA="$(echo '금지고래' | git hash-object -w --stdin)"
run_hook "refs/tags/blob $BLOB_SHA refs/tags/blob $ZERO"
expect '훅: 커밋이 아닌 것을 올리면 실패한다' 2

echo
echo "통과 $PASSED, 실패 $FAILED"
[ "$FAILED" -eq 0 ]
