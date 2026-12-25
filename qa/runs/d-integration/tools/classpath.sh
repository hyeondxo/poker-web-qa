#!/bin/sh
# sbt가 알려 주는 classpath를 한 줄로 출력한다. 저장소가 만든 jar는 둘 폴더로 복사해, 저장소를 다시 컴파일해도 바뀌지 않게 한다.
# 사용법: classpath.sh <저장소> <모듈: poker-scenario의 scenario나 server> <jar를 둘 폴더>
# Coursier 캐시는 COURSIER_CACHE, macOS의 기본 위치, 리눅스의 기본 위치 순서로 찾는다.
set -eu
repo=$(cd "$1" && pwd); mkdir -p "$3"; lib=$(cd "$3" && pwd)
for dir in "${COURSIER_CACHE:-}" "$HOME/Library/Caches/Coursier/v1" "${XDG_CACHE_HOME:-$HOME/.cache}/coursier/v1"; do
  if [ -n "$dir" ] && [ -d "$dir" ]; then cache=$dir; break; fi
done
[ -n "${cache:-}" ] || { echo "Coursier 캐시 폴더를 찾지 못했습니다. COURSIER_CACHE로 알려 주세요" >&2; exit 1; }
(cd "$repo" && sbt "print $2/Runtime/fullClasspath") > "$lib/sbt.log" 2>&1 || { tail -20 "$lib/sbt.log" >&2; exit 1; }
cp=
for entry in $(sed -n 's/^.*Attributed(\([^)>]*\).*$/\1/p' "$lib/sbt.log"); do
  case $entry in
    '${OUT}'*) file=$repo/target/out${entry#'${OUT}'}; [ -e "$file" ] || { echo "없음: $file" >&2; exit 1; }; cp -R "$file" "$lib/"; file=$lib/$(basename "$file") ;;
    '${CSR_CACHE}'*) file=$cache${entry#'${CSR_CACHE}'} ;;
    *) file=$entry ;;
  esac
  [ -e "$file" ] || { echo "없음: $file" >&2; exit 1; }
  cp=${cp:+$cp:}$file
done
[ -n "$cp" ] || { echo "classpath를 읽지 못했습니다. $lib/sbt.log를 보세요" >&2; exit 1; }
printf '%s\n' "$cp"
