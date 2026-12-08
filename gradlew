#!/usr/bin/env sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
PROPS="$ROOT/gradle/wrapper/gradle-wrapper.properties"
VERSION=$(sed -n 's/^distributionUrl=.*gradle-\([0-9.]*\)-bin\.zip.*/\1/p' "$PROPS")
if [ -z "$VERSION" ]; then
  echo "Unable to read Gradle version from $PROPS" >&2
  exit 1
fi

BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/mila-wrapper"
DIST="$BASE/gradle-$VERSION"
ZIP="$BASE/gradle-$VERSION-bin.zip"
mkdir -p "$BASE"
if [ ! -x "$DIST/bin/gradle" ]; then
  if [ ! -f "$ZIP" ]; then
    URL="https://services.gradle.org/distributions/gradle-$VERSION-bin.zip"
    echo "Downloading Gradle $VERSION..." >&2
    if command -v curl >/dev/null 2>&1; then curl -fL "$URL" -o "$ZIP"
    elif command -v wget >/dev/null 2>&1; then wget -O "$ZIP" "$URL"
    else echo "Install curl or wget to download Gradle." >&2; exit 1
    fi
  fi
  command -v unzip >/dev/null 2>&1 || { echo "Install unzip to extract Gradle." >&2; exit 1; }
  unzip -q -o "$ZIP" -d "$BASE"
fi
exec "$DIST/bin/gradle" -p "$ROOT" "$@"
