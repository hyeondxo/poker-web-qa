#!/usr/bin/env bash
# 직접 실행할 케이스 10개의 방을 만든다. 저장소 맨 위에서 실행한다. 이 스크립트는 어느 폴더에 있어도 된다.
#   bash <이 폴더>/start.sh            켜고 10개를 모두 만듦. 이미 켜져 있으면 10개를 새로 만듦
#   bash <이 폴더>/start.sh R08-02     그 케이스만 처음부터 다시 만듦(여러 개를 적어도 됨)
# 게임 서버(127.0.0.1:8080, 테스트 모드)와 화면(127.0.0.1:5173)은 이 컴퓨터에서만 열린다. 끄는 것은 stop.sh.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
state=${TMPDIR:-/tmp}; state=${state%/}/poker-web-qa-manual
fail() { printf '\n멈춤: %s\n' "$*" >&2; exit 1; }

[ -f compose.dev.yaml ] && [ -f server/test-mode.conf ] && [ -d qa/scenarios ] || fail "저장소 맨 위 폴더에서 실행하세요(compose.dev.yaml이 있는 폴더)."
for tool in docker java sbt node pnpm curl lsof; do command -v "$tool" >/dev/null || fail "$tool 이(가) 없습니다. README의 '개발용 실행과 테스트'에 적힌 것을 먼저 설치하세요."; done

# 켤 때 적어 둔 프로세스가 아직 그 프로세스인지(번호가 다른 프로그램에 다시 쓰였으면 아님)
alive() { [ -f "$state/$1" ] && { read -r pid && read -r born; } < "$state/$1" && [ "$(ps -o lstart= -p "$pid" 2>/dev/null | xargs)" = "$born" ]; }

if alive server && alive web; then
  [ "$(cat "$state/repo")" = "$PWD" ] || fail "다른 폴더의 저장소로 이미 켜져 있습니다. 먼저 stop.sh로 끄세요."
  exec node "$here/rooms.mjs" "$@"
fi
if [ -d "$state" ]; then fail "앞에서 켠 것이 일부만 남아 있습니다. 먼저 stop.sh를 실행하세요."; fi
node "$here/rooms.mjs" --check "$@"

for port in 8080 5173; do
  used=$(lsof -nP -iTCP:$port -sTCP:LISTEN 2>/dev/null || true)
  [ -z "$used" ] || fail "$port 포트를 다른 프로그램이 쓰고 있습니다. 끄지 않았습니다. 확인한 뒤 직접 끄고 다시 실행하세요.
$used
Docker로 켠 게임이면 저장소 맨 위에서 docker compose down으로 끕니다."
done
docker info >/dev/null 2>&1 || fail "Docker가 켜져 있지 않습니다. Docker Desktop을 켜고 다시 실행하세요."
[ -z "$(docker compose -f compose.yaml ps -q app 2>/dev/null)" ] || fail "Docker로 켠 게임이 있습니다. 개발용 게임과 함께 켜지 않습니다. docker compose down으로 끄고 다시 실행하세요."
if [ -n "$(docker compose -f compose.dev.yaml ps -q cassandra 2>/dev/null)" ]; then db=already; else
  db=started; used=$(lsof -nP -iTCP:9042 -sTCP:LISTEN 2>/dev/null || true); [ -z "$used" ] || fail "9042 포트를 다른 프로그램이 쓰고 있습니다. 끄지 않았습니다.
$used"
fi

(umask 077; mkdir "$state"); printf '%s\n' "$PWD" > "$state/repo"
trap 'code=$?; if [ $code -ne 0 ]; then echo "켜지 못해 지금까지 켠 것을 끕니다."; for f in db web server; do [ ! -f "$state/$f.log" ] || { echo "--- $f 기록의 끝"; tail -n 15 "$state/$f.log"; }; done; bash "$here/stop.sh" || true; fi; exit $code' EXIT
trap 'exit 130' INT TERM

echo "1/4 저장소(Cassandra)를 켭니다. 처음에는 이미지를 받느라 몇 분 걸립니다."
echo "$db" > "$state/db"
docker compose -f compose.dev.yaml up -d --wait > "$state/db.log" 2>&1

if [ ! -d web/node_modules ]; then
  echo "2/4 화면에 필요한 것을 설치합니다(처음 한 번)."
  (cd web && pnpm install --frozen-lockfile) > "$state/web.log" 2>&1
else echo "2/4 화면에 필요한 것은 이미 있습니다."; fi

# 자기 프로세스 묶음으로 켜서, 끌 때 이것과 자식만 끈다.
launch() { # 이름 폴더 명령...
  local name=$1 dir=$2; shift 2
  set -m; (cd "$dir" && exec "$@") >> "$state/$name.log" 2>&1 < /dev/null & local pid=$!; set +m
  printf '%s\n%s\n' "$pid" "$(ps -o lstart= -p "$pid" | xargs)" > "$state/$name"
}
wait_for() { # 이름 주소 초
  local name=$1 url=$2 left=$3
  until curl -s -o /dev/null --max-time 2 "$url"; do
    alive "$name" || fail "$name 이(가) 켜지다가 꺼졌습니다."
    left=$((left - 1)); [ "$left" -gt 0 ] || fail "$name 이(가) 제때 켜지지 않았습니다."; sleep 1
  done
}
echo "3/4 게임 서버를 테스트 모드로 켭니다. 처음에는 컴파일하느라 몇 분 걸립니다."
# 끝난 핸드를 천천히 볼 수 있게 다음 핸드까지 45초를 둔다(보통의 게임은 4초).
launch server . env -u POKER_WEB_DIR -u POKER_PUBLIC_HOST -u POKER_PUBLIC_PORT -u POKER_CASSANDRA \
  POKER_HOST=127.0.0.1 POKER_PORT=8080 POKER_HAND_PAUSE_MS=45000 POKER_TEST_CONFIG=server/test-mode.conf sbt server/run
wait_for server http://127.0.0.1:8080/api/config 900
config=$(curl -s http://127.0.0.1:8080/api/config)
[[ $config == *'"testMode":true'* ]] || fail "테스트 모드로 켜지지 않았습니다."

echo "4/4 화면을 켭니다."
launch web web env POKER_PORT=8080 pnpm exec vite --host 127.0.0.1 --port 5173 --strictPort
wait_for web http://127.0.0.1:5173/ 60

open=$(for port in 8080 5173 9042; do lsof -nP -iTCP:$port -sTCP:LISTEN 2>/dev/null | awk 'NR>1 {print $9}'; done | sort -u)
for address in $open; do case $address in 127.0.0.1:*|'[::1]:'*|'[::ffff:127.0.0.1]:'*) ;; *) fail "이 컴퓨터 밖에서도 열리는 주소가 있습니다: $address" ;; esac; done
echo "켜졌습니다. 이 컴퓨터에서만 열립니다: $(echo $open)"
node "$here/rooms.mjs" "$@"
