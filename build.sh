#!/usr/bin/env bash
set -euo pipefail

GERRIT_DIR="${1:-${GERRIT_DIR:-}}"
if [[ -n "$GERRIT_DIR" ]]; then GERRIT_DIR="$(realpath "$GERRIT_DIR")"; fi
cd "$(dirname "$0")"
if [[ -z "$GERRIT_DIR" || ! -f "$GERRIT_DIR/bazel-bin/gerrit.war" ]]; then
  echo "Usage: $0 /path/to/gerrit (after building //:gerrit with the AttachmentStorage CL)" >&2
  exit 1
fi
mkdir -p .build-libs
for spec in \
    server:com_google_gerrit_server_libserver \
    entities:com_google_gerrit_entities_libentities \
    extensions:com_google_gerrit_extensions_libapi; do
  name="${spec%%:*}"
  jar="${spec#*:}"
  unzip -p "$GERRIT_DIR/bazel-bin/gerrit.war" "WEB-INF/lib/$jar.jar" > ".build-libs/$name.jar"
done
mvn package
