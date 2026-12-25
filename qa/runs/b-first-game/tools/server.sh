#!/bin/sh
# 저장소의 컴파일된 서버를 정해진 포트로 켜거나 끈다. 켤 때 Java 인자 파일이 필요하다(README.md 참고).
# 사용법: server.sh start <포트> <핸드 사이 ms> <봇 지연> <로그 파일> <Java 인자 파일> | server.sh stop <포트> | server.sh kill <포트>
set -eu
case $1 in
  start)
    POKER_PORT=$2 POKER_HAND_PAUSE_MS=$3 POKER_BOT_DELAY_MS=$4 nohup java @"$6" >> "$5" 2>&1 < /dev/null &
    for _ in $(seq 1 120); do curl -s -o /dev/null "http://127.0.0.1:$2/api/rooms/ZZZZZZ" && exit 0; sleep 0.5; done
    echo "서버가 켜지지 않음"; exit 1 ;;
  stop) lsof -ti "tcp:$2" -sTCP:LISTEN | xargs kill ;;
  kill) lsof -ti "tcp:$2" -sTCP:LISTEN | xargs kill -9 ;;
esac
