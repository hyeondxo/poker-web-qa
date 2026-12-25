#!/bin/sh
# 저장소를 컴파일하고, 직접 부르는 프로그램 세 개를 작업 폴더에 컴파일한다. 저장소의 파일은 고치지 않는다.
# 사용법: setup.sh <저장소> <작업 폴더> [server]     server를 주면 server.sh가 쓰는 Java 인자 파일(<작업>/server.args)도 만든다.
set -eu
tools=$(cd "$(dirname "$0")" && pwd); repo=$(cd "$1" && pwd); mkdir -p "$2/classes"; work=$(cd "$2" && pwd)
cp=$(sh "$tools/classpath.sh" "$repo" scenario "$work/lib-scenario")
# ShuffleStats는 서버의 코드를 부르므로 아래에서 따로 컴파일한다.
server=${3:-}; set --; for f in "$tools"/*.java; do case $f in */ShuffleStats.java) ;; *) set -- "$@" "$f" ;; esac; done
javac -nowarn -cp "$cp" -d "$work/classes" "$@"
printf '%s\n' "$work/classes:$cp" > "$work/classpath.txt"
printf -- '-cp "%s"\n' "$work/classes:$cp" > "$work/java.args"
if [ "$server" = server ]; then
  cp=$(sh "$tools/classpath.sh" "$repo" server "$work/lib-server")
  printf -- '-classpath\n"%s"\npoker.server.runServer\n' "$cp" > "$work/server.args"
  mkdir -p "$work/shuffle"; javac -nowarn -cp "$cp" -d "$work/shuffle" "$tools/ShuffleStats.java"
  printf -- '-cp "%s"\n' "$work/shuffle:$cp" > "$work/shuffle.args"
fi
echo "준비됨: $work"
