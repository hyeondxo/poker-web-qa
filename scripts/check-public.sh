#!/bin/bash
# 공개 전 검사: 금지어가 파일이나 아직 올리지 않은 커밋에 있으면 실패한다.
#
#   scripts/check-public.sh                     파일과 지금 브랜치의 이름, 커밋을 검사한다
#   scripts/check-public.sh --pre-push <원격>   pre-push 훅이 부른다(표준 입력으로 ref 목록을 받음)
#
# 금지어 목록: 환경 변수 PUBLIC_DENYLIST, 없으면 ~/.config/poker-web-qa/denylist.txt
#   UTF-8로 한 줄에 확장 정규식(grep -E) 하나. 대소문자를 구분하지 않는다. 빈 줄과 #로 시작하는 줄은 건너뛴다.
#
# 종료 코드: 0 문제없음, 1 금지어 발견, 2 검사할 수 없음(목록이나 git의 문제)
# 걸린 말과 목록의 내용은 출력하지 않는다. macOS 기본 bash 3.2와 perl로 돈다.
# 네트워크를 쓰지 않는다. 이미 올린 커밋인지는 로컬의 원격 추적 브랜치로 판단한다.
set -u
set -f
unset GREP_OPTIONS

TMP="$(mktemp -d)" || exit 2
trap 'rm -rf "$TMP"' EXIT
PATTERNS="$TMP/patterns"
BLOB="$TMP/blob"
FOUND=0

die() {
  echo "검사 실패: $1" >&2
  exit 2
}

# --- 목록 읽기 ---

load_patterns() {
  local list="${PUBLIC_DENYLIST:-${HOME:-}/.config/poker-web-qa/denylist.txt}"
  local line number=0
  [ -f "$list" ] && [ -r "$list" ] || die '금지어 목록을 읽을 수 없습니다.'
  # BOM을 떼고, 자모가 분리된 한글을 합친다. UTF-8이 아니면 실패한다.
  perl -MEncode -MUnicode::Normalize -0777 -ne '
    my $text = decode("UTF-8", $_, Encode::FB_CROAK);
    $text =~ s/^\x{FEFF}//;
    print encode("UTF-8", NFC($text));
  ' < "$list" > "$TMP/list" 2>/dev/null || die '금지어 목록을 UTF-8로 읽을 수 없습니다.'
  : > "$PATTERNS"
  while IFS= read -r line || [ -n "$line" ]; do
    number=$((number + 1))
    # 앞뒤 빈칸과 윈도우 줄바꿈을 뗀다.
    line="${line#"${line%%[![:space:]]*}"}"
    line="${line%"${line##*[![:space:]]}"}"
    case "$line" in '' | '#'*) continue ;; esac
    # 빈 줄에 대어 보아 1(안 걸림)이 아니면 잘못된 정규식이거나 무엇에나 걸리는 정규식이다.
    echo | grep -qiE -e "$line" 2>/dev/null
    [ $? -eq 1 ] || die "금지어 목록의 ${number}번째 줄이 올바른 정규식이 아닙니다."
    printf '%s\n' "$line" >> "$PATTERNS"
  done < "$TMP/list"
  [ -s "$PATTERNS" ] || die '금지어 목록이 비었습니다.'
}

# --- 찾기 ---

# decode_variants <파일> <출력 앞부분>
# 다른 인코딩으로 적힌 말도 찾도록, 파일을 UTF-8, CP949(EUC-KR), UTF-16으로 읽은 결과를 각각 UTF-8로 쓴다.
# 어느 인코딩인지 추측하지 않고 모두 해 본다. 자모가 분리된 한글(NFD)은 합친다.
# UTF-16은 앞에 다른 글이 붙어 홀수 위치에서 시작할 수도 있어 한 바이트 밀어서도 읽는다.
decode_variants() {
  perl -e '
    use strict;
    use warnings;
    my ($in, $out) = @ARGV;
    open my $input, "<:raw", $in or exit 1;
    my $raw = do { local $/; <$input> };
    $raw = "" unless defined $raw;
    # 보통의 영문과 숫자뿐이면 어떻게 읽어도 같다.
    exit 0 if $raw !~ /[^\x09\x0a\x0d\x20-\x7e]/;
    require Encode;
    require Unicode::Normalize;
    my @variants = (["UTF-8", 0], ["cp949", 0]);
    push @variants, [$_, 0], [$_, 1] for "UTF-16LE", "UTF-16BE";
    my $number = 0;
    for my $variant (@variants) {
      my ($encoding, $offset) = @$variant;
      my $bytes = substr $raw, $offset;
      chop $bytes if $encoding =~ /16/ && length($bytes) % 2;
      my $text = Unicode::Normalize::NFC(Encode::decode($encoding, $bytes));
      open my $output, ">:raw", $out . $number++ or exit 1;
      print $output Encode::encode("UTF-8", $text) or exit 1;
      close $output or exit 1;
    }
  ' "$1" "$2" 2>/dev/null
}

# grep_lines <로캘> <파일>: 걸린 줄의 번호를 $TMP/lines에 더한다.
grep_lines() {
  LC_ALL="$1" grep -aniE -f "$PATTERNS" "$2" > "$TMP/hits" 2>/dev/null
  [ $? -le 1 ] || return 2
  LC_ALL=C cut -d: -f1 "$TMP/hits" >> "$TMP/lines" || return 2
}

# 표준 입력에서 걸린 줄의 번호를 출력한다.
# 바이너리의 깨진 글자 때문에 놓치지 않도록 바이트 단위(C)로도 한 번 더 찾는다.
matching_lines() {
  local number
  cat > "$TMP/input" || return 2
  : > "$TMP/lines"
  rm -f "$TMP/variant."{0,1,2,3,4,5} || return 2
  grep_lines "$UTF8_LOCALE" "$TMP/input" || return 2
  grep_lines C "$TMP/input" || return 2
  decode_variants "$TMP/input" "$TMP/variant." || return 2
  for number in 0 1 2 3 4 5; do
    [ -e "$TMP/variant.$number" ] || continue
    grep_lines "$UTF8_LOCALE" "$TMP/variant.$number" || return 2
  done
  sort -nu "$TMP/lines"
}

# scan <표시할 이름>: 표준 입력을 검사하고 걸린 줄마다 "이름:줄"을 출력한다.
scan() {
  local lines number
  lines="$(matching_lines)" || die "$1 검사 중 오류가 났습니다."
  for number in $lines; do
    echo "$1:$number"
    FOUND=$((FOUND + 1))
  done
}

is_forbidden() {
  local lines
  lines="$(printf '%s\n' "$1" | matching_lines)" || die '이름 검사 중 오류가 났습니다.'
  [ -n "$lines" ]
}

# 경로에서 걸린 부분을 ***로 가린다.
mask_path() {
  local rest="$1" part masked=''
  if ! is_forbidden "$1"; then
    printf '%s' "$1"
    return
  fi
  while [ -n "$rest" ]; do
    part="${rest%%/*}"
    if [ "$part" = "$rest" ]; then rest=''; else rest="${rest#*/}"; fi
    if is_forbidden "$part"; then part='***'; fi
    masked="$masked${masked:+/}$part"
  done
  # 여러 폴더에 걸친 말이면 통째로 가린다.
  if is_forbidden "$masked"; then masked='***'; fi
  printf '%s' "$masked"
}

# read_blob <객체>: 내용을 $BLOB에 담는다.
# macOS의 git은 인자의 한글 자모를 합치므로, 자모가 분리된 이름도 찾도록 끈다.
read_blob() {
  git -c core.precomposeunicode=false cat-file blob "$1" > "$BLOB" 2>/dev/null
}

# read_message <커밋>: 커밋 메시지를 $BLOB에 담는다.
# git show는 NUL에서 끊기므로, NUL이 있으면(UTF-16) 객체에서 직접 꺼낸다.
read_message() {
  git cat-file commit "$1" > "$TMP/commit" || return 1
  perl -0777 -ne 'if (/\0/) { s/^.*?\n\n//s; print }' "$TMP/commit" > "$BLOB" || return 1
  [ -s "$BLOB" ] || git show -s --format=%B "$1" > "$BLOB"
}

# scan_file <앞에 붙일 글> <경로>: $BLOB에 담긴 내용과 경로를 검사한다.
scan_file() {
  local label
  label="$(mask_path "$2")" || exit 2
  if [ "$label" != "$2" ]; then
    echo "$1$label (파일 이름)"
    FOUND=$((FOUND + 1))
  fi
  scan "$1$label" < "$BLOB"
}

# --- 검사 대상 ---

# 없는 경로가 정말 지워진 것인지, 폴더에 들어갈 수 없어서 안 보이는 것인지 가린다.
is_deleted() {
  local parent="$1"
  while [ "$parent" != . ]; do
    parent="$(dirname "$parent")" || return 1
    if [ -e "$parent" ]; then
      [ ! -d "$parent" ] || [ -x "$parent" ]
      return
    fi
  done
}

scan_worktree() {
  local path
  # git은 읽을 수 없는 폴더를 경고만 하고 건너뛰므로 경고가 있으면 실패로 본다.
  git ls-files -z --cached --others --exclude-standard > "$TMP/files" 2> "$TMP/warnings" ||
    die 'git ls-files가 실패했습니다.'
  [ ! -s "$TMP/warnings" ] || die '읽을 수 없는 폴더가 있습니다.'
  while IFS= read -r -d '' path; do
    if [ -L "$path" ]; then
      readlink "$path" > "$BLOB" || die '심볼릭 링크를 읽을 수 없습니다.'
    elif [ -f "$path" ]; then
      # 셸의 오류 글에는 파일 이름이 그대로 나오므로 버리고, 가린 이름을 보여 준다.
      { cat < "$path" > "$BLOB"; } 2>/dev/null || die "파일을 읽을 수 없습니다: $(mask_path "$path")"
    elif [ -e "$path" ]; then
      die '검사할 수 없는 경로(하위 저장소 등)가 있습니다.'
    else
      is_deleted "$path" || die "들어갈 수 없는 폴더의 파일입니다: $(mask_path "$path")"
      # 지웠지만 아직 스테이지에는 남은 파일. 내용은 scan_index가 본다.
      : > "$BLOB"
    fi
    scan_file '' "$path"
  done < "$TMP/files"
}

# 작업 폴더와 다른 스테이지의 내용
scan_index() {
  local path
  git diff --name-only -z --no-ext-diff > "$TMP/files" 2>/dev/null || die 'git diff가 실패했습니다.'
  while IFS= read -r -d '' path; do
    read_blob ":0:$path" || die '스테이지의 내용을 읽을 수 없습니다.'
    scan_file '스테이지 ' "$path"
  done < "$TMP/files"
}

# 커밋마다 메시지, 작성자, 바뀐 파일의 전체 내용을 본다. 나중 커밋에서 지운 말도 잡힌다.
scan_commits() {
  local commit short path
  git rev-list "$@" --not --remotes="$REMOTE" > "$TMP/commits" || die 'git rev-list가 실패했습니다.'
  while IFS= read -r commit; do
    short="$(git rev-parse --short=12 "$commit")" || die '커밋을 읽을 수 없습니다.'
    read_message "$commit" || die '커밋 메시지를 읽을 수 없습니다.'
    scan "커밋 $short 메시지" < "$BLOB"
    git show -s --format='%an <%ae>%n%cn <%ce>' "$commit" > "$BLOB" || die '커밋 작성자를 읽을 수 없습니다.'
    scan "커밋 $short 작성자" < "$BLOB"
    git diff-tree -r -m --root --no-commit-id --name-only --diff-filter=d -z "$commit" > "$TMP/files" ||
      die 'git diff-tree가 실패했습니다.'
    while IFS= read -r -d '' path; do
      read_blob "$commit:$path" || die "커밋 ${short}의 파일을 읽을 수 없습니다."
      scan_file "커밋 $short " "$path"
    done < "$TMP/files"
  done < "$TMP/commits"
}

# scan_ref <이름> <sha>: pre-push가 넘긴 ref 하나를 검사하고 올릴 커밋을 COMMITS에 더한다.
# 태그는 객체 전체(이름, 만든 사람, 메시지)를 본다. 줄 번호는 git cat-file tag <태그>의 줄이다.
scan_ref() {
  local sha="$2" type short
  printf '%s\n' "$1" > "$BLOB"
  scan "올리는 ref 이름" < "$BLOB"
  while :; do
    type="$(git cat-file -t "$sha" 2>/dev/null)" || die '올리는 객체를 읽을 수 없습니다.'
    [ "$type" = tag ] || break
    short="$(git rev-parse --short=12 "$sha")" || die '태그를 읽을 수 없습니다.'
    git cat-file tag "$sha" > "$BLOB" || die '태그를 읽을 수 없습니다.'
    scan "태그 $short" < "$BLOB"
    sha="$(sed -n '1s/^object //p' "$BLOB")"
  done
  [ "$type" = commit ] || die '커밋이 아닌 것을 가리키는 ref는 검사할 수 없습니다.'
  COMMITS+=("$sha")
}

# --- 시작 ---

ROOT="$(git rev-parse --show-toplevel 2>/dev/null)" || die 'git 저장소가 아닙니다.'
cd "$ROOT" || die '저장소로 들어갈 수 없습니다.'

UTF8_LOCALE=C
for candidate in en_US.UTF-8 C.UTF-8; do
  if [ "$(LC_ALL=$candidate locale charmap 2>/dev/null)" = 'UTF-8' ]; then
    UTF8_LOCALE=$candidate
    break
  fi
done

load_patterns

REMOTE=origin
COMMITS=()
case "${1:-}" in
  '')
    if git symbolic-ref -q --short HEAD > "$BLOB"; then scan '브랜치 이름' < "$BLOB"; fi
    if git rev-parse -q --verify HEAD > /dev/null; then COMMITS=(HEAD); fi
    ;;
  --pre-push)
    REMOTE="${2:?원격 이름이 필요합니다}"
    while read -r local_ref local_sha remote_ref _; do
      case "$local_sha" in
        *[!0]*) scan_ref "$local_ref"$'\n'"$remote_ref" "$local_sha" ;; # 0으로만 된 값은 원격 브랜치 삭제다.
      esac
    done
    ;;
  *) die '알 수 없는 인자입니다.' ;;
esac

scan_worktree
scan_index
if [ "${#COMMITS[@]}" -gt 0 ]; then
  scan_commits "${COMMITS[@]}"
fi

if [ "$FOUND" -gt 0 ]; then
  echo "공개하면 안 되는 말이 ${FOUND}곳에 있습니다." >&2
  exit 1
fi
echo '공개 전 검사: 0건'
