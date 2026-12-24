#!/bin/bash
set -e
cd "$(dirname "$0")/.."
out=${1:?name of the library, or training for the recording program}; shift
work=route-native/work; central=https://repo.maven.apache.org/maven2
mkdir -p "$work/classes" "$work/lib" "$(dirname "$out")"
fetch() { [ -f "$work/lib/$(basename "$1")" ] || curl -sfL --retry 5 --retry-all-errors -o "$work/lib/$(basename "$1")" "$central/$1"; }
fetch com/google/code/gson/gson/2.8.0/gson-2.8.0.jar
fetch io/github/spair/imgui-java-binding/1.86.12/imgui-java-binding-1.86.12.jar
s=':'; tool=native-image
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) s=';'; tool=native-image.cmd;; esac
cp="$work/lib/gson-2.8.0.jar$s$work/lib/imgui-java-binding-1.86.12.jar"
find core/src/main/java -name '*.java' > "$work/sources"
"${GRAALVM_HOME:+$GRAALVM_HOME/bin/}javac" --release 8 -encoding UTF-8 -nowarn -proc:none -d "$work/classes" -cp "$cp" "@$work/sources"
"${GRAALVM_HOME:+$GRAALVM_HOME/bin/}javac" -nowarn -proc:none -d "$work/classes" -cp "$work/classes" $(find route-native/src -name '*.java')
cp -r core/src/main/resources/. "$work/classes/"
config="$work/classes/META-INF/native-image/route"; mkdir -p "$config"
{
  echo '['
  grep -rlE '(implements|extends) .*(RouteSmoother|RouteEngine)' core/src/main/java | sed 's#^core/src/main/java/##;s#\.java$##;s#/#.#g' \
    | sed 's#.*#  {"name": "&", "allDeclaredConstructors": true}#' | paste -sd, -
  echo ']'
} > "$config/reflect-config.json"
what=(--shared -o "$out")
[ "$out" = training ] && what=(--pgo-instrument -o "$work/training" de.legoshi.parkourcalc.core.RouteTraining)
"${GRAALVM_HOME:+$GRAALVM_HOME/bin/}$tool" "@route-native/options" "$@" -cp "$work/classes$s$cp" "${what[@]}"
source=$(git rev-parse HEAD:core/src/main/java)
git diff --quiet HEAD -- core/src/main || source=changed
[ "$out" = training ] || echo "$source" > "$out.source"
