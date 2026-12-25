#!/bin/sh
# 저장소의 컴파일된 서버를 정해진 포트로 켜거나 끈다. 이 스크립트로 켠 서버만 끈다. Java 인자 파일은 setup.sh <저장소> <작업> server로 만든다.
# 사용법: server.sh start <포트> <핸드 사이 ms> <봇 지연> <로그 파일> <Java 인자 파일> | server.sh stop <포트> | server.sh kill <포트>
set -eu
pid=${TMPDIR:-/tmp}/poker-server-$2.pid
case $1 in
  start)
    if curl -s -o /dev/null "http://127.0.0.1:$2/"; then echo "$2 포트를 이미 쓰고 있음"; exit 1; fi
    POKER_PORT=$2 POKER_HAND_PAUSE_MS=$3 POKER_BOT_DELAY_MS=$4 nohup java @"$6" >> "$5" 2>&1 < /dev/null &
    echo $! > "$pid"
    for _ in $(seq 1 120); do
      curl -s -o /dev/null "http://127.0.0.1:$2/api/rooms/ZZZZZZ" && exit 0
      kill -0 "$(cat "$pid")" 2>/dev/null || break
      sleep 0.5
    done
    echo "서버가 켜지지 않음. $5를 보세요"; exit 1 ;;
  stop) kill "$(cat "$pid")"; rm -f "$pid" ;;
  kill) kill -9 "$(cat "$pid")"; rm -f "$pid" ;;
esac
