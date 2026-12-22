#!/usr/bin/env sh
set -eu
GRADLE_VERSION="8.11.1"
DIST_DIR="$HOME/.gradle/wrapper/dists/gradle-${GRADLE_VERSION}-bin"
ZIP_PATH="/tmp/gradle-${GRADLE_VERSION}-bin.zip"
APP_HOME="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"

if [ ! -d "$DIST_DIR" ]; then
  mkdir -p "$DIST_DIR"
  curl -fsSL "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip" -o "$ZIP_PATH"
  unzip -q "$ZIP_PATH" -d "$DIST_DIR"
fi

GRADLE_BIN="$(find "$DIST_DIR" -maxdepth 3 -type f -name gradle | head -n 1)"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
exec "$GRADLE_BIN" -p "$APP_HOME" "$@"
