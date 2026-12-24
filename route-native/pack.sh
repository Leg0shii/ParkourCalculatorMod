#!/bin/bash
set -e
to=${1:?folder for gradle -ProuteNative}; shift
here=$(git -C "$(dirname "$0")" rev-parse HEAD:core/src/main/java)
mkdir -p "$to"
for library in "$@"; do
  [ "$(cat "$library.source")" = "$here" ] || { echo "$library was built from other sources"; exit 1; }
  name=$(basename "$library"); python=$(command -v python3 || command -v python)
  cp "$library" "$to/$name"
  echo "$("$python" -c 'import sys,zlib;print("%x" % zlib.crc32(open(sys.argv[1],"rb").read()))' "$library")-$(wc -c < "$library" | tr -d ' ')" > "$to/$name.mark"
done
ls -la "$to"
