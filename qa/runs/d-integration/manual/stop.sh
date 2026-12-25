#!/usr/bin/env bash
# start.sh가 켠 것만 끈다. 저장소 맨 위에서 실행한다. 저장된 판(볼륨)은 지우지 않는다.
set -uo pipefail
state=${TMPDIR:-/tmp}; state=${state%/}/poker-web-qa-manual
[ -d "$state" ] || { echo "start.sh로 켠 것이 없습니다."; exit 0; }
repo=$(cat "$state/repo"); left=0

for name in web server; do
  [ -f "$state/$name" ] || continue
  { read -r pid; read -r born; } < "$state/$name"
  # 맨 처음 프로세스가 끝났어도 같은 묶음의 자식이 남았을 수 있다. 번호가 다른 프로그램에 다시 쓰였으면 건드리지 않는다.
  now=$(ps -o lstart= -p "$pid" 2>/dev/null | xargs)
  if [ -n "$now" ] && [ "$now" != "$born" ]; then echo "$name: 이미 꺼져 있습니다."; continue; fi
  kill -TERM -- "-$pid" 2>/dev/null || { echo "$name: 이미 꺼져 있습니다."; continue; }
  for _ in $(seq 1 40); do kill -0 -- "-$pid" 2>/dev/null || break; sleep 0.5; done
  if kill -0 -- "-$pid" 2>/dev/null; then kill -KILL -- "-$pid" 2>/dev/null; sleep 1; fi
  if kill -0 -- "-$pid" 2>/dev/null; then echo "$name: 끄지 못했습니다(프로세스 묶음 $pid)."; left=1; else echo "$name: 껐습니다."; fi
done

if [ "$(cat "$state/db" 2>/dev/null)" = started ]; then
  if docker compose -f "$repo/compose.dev.yaml" down > "$state/db-down.log" 2>&1; then echo "저장소(Cassandra): 껐습니다. 저장된 판은 볼륨에 남아 있습니다."
  else echo "저장소(Cassandra): 끄지 못했습니다."; tail -n 5 "$state/db-down.log"; left=1; fi
elif [ -f "$state/db" ]; then echo "저장소(Cassandra): start.sh 전부터 켜져 있던 것이라 그대로 둡니다."; fi
[ "$left" = 0 ] && rm -rf "$state"
exit "$left"
