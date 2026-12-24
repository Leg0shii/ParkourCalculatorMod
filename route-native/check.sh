#!/bin/bash
set -e
cd "$(dirname "$0")/.."
library=${1:?library to check}; java=${2:-java}
work=route-native/work; central=https://repo.maven.apache.org/maven2; s=':'
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) s=';'; library=$(cygpath -m "$(realpath "$library")");; *) library=$(realpath "$library");; esac
for jar in junit/junit/4.13.2/junit-4.13.2.jar org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar; do
  [ -f "$work/lib/$(basename "$jar")" ] || curl -sfL --retry 5 --retry-all-errors -o "$work/lib/$(basename "$jar")" "$central/$jar"
done
cp="$work/classes"; for jar in "$work"/lib/*.jar; do cp="$cp$s$jar"; done
mkdir -p "$work/tests"
"${GRAALVM_HOME:+$GRAALVM_HOME/bin/}javac" --release 8 -encoding UTF-8 -nowarn -proc:none -implicit:class -d "$work/tests" -cp "$cp" -sourcepath core/src/test/java \
  core/src/test/java/de/legoshi/parkourcalc/core/RouteOwnProcessTest.java
"$java" -Dpkc.route.helper=true -Dpkc.route.helperProgram="$library" -cp "$work/tests$s$cp" org.junit.runner.JUnitCore de.legoshi.parkourcalc.core.RouteOwnProcessTest
