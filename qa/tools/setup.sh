#!/bin/sh
# 저장소를 컴파일하고, 직접 부르는 재생 프로그램을 작업 폴더에 컴파일한다. 저장소의 파일은 고치지 않는다.
# 사용법: setup.sh <저장소> <작업 폴더> [Coursier 캐시 폴더]
set -eu
tools=$(cd "$(dirname "$0")" && pwd); repo=$(cd "$1" && pwd); mkdir -p "$2/classes"; work=$(cd "$2" && pwd)
case $(uname) in
  Darwin) default=$HOME/Library/Caches/Coursier/v1 ;;
  *) default=${XDG_CACHE_HOME:-$HOME/.cache}/coursier/v1 ;;
esac
cache=${3:-${COURSIER_CACHE:-$default}}
(cd "$repo" && sbt scenario/compile > "$work/compile.log" 2>&1) || { cat "$work/compile.log"; exit 1; }
cp=$repo/target/out/jvm/scala-3.3.9/poker-scenario/classes:$repo/target/out/jvm/scala-3.3.9/poker-engine/classes
for jar in scala3-library_3-3.3.9 ujson_3-4.4.3 upickle-core_3-4.4.3 geny_3-1.1.1 scala-library-2.13.18; do
  file=$(find "$cache" -name "$jar.jar" | head -1); [ -n "$file" ] || { echo "$jar.jar가 없습니다"; exit 1; }
  cp=$cp:$file
done
javac -nowarn -cp "$cp" -d "$work/classes" "$tools"/*.java
printf '%s\n' "$work/classes:$cp" > "$work/classpath.txt"
echo "준비됨: $work"
