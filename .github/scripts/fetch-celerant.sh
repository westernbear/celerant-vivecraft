#!/usr/bin/env bash
# Fetch the Celerant API and loader JARs this addon compiles against and runs with.
set -euo pipefail

REPO="westernbear/celerant"
DIR="${HOME}/.celerant/celerant"
TAG="v$(sed -n 's/^celerant_version=//p' gradle.properties | head -n1)"

mkdir -p "$DIR"

download() {
	local pattern="$1"
	gh release download "$TAG" --repo "$REPO" --dir "$DIR" --clobber --pattern "$pattern" 2>/dev/null || true
}

download "celerant-api-*.jar"
download "Celerant-Fabric-*.jar"
download "Celerant-NeoForge-*.jar"

jar_present() {
	find "$DIR" -maxdepth 1 -type f -name "$1" ! -name '*-sources*' ! -name '*-javadoc*' | grep -q .
}

jar_present "celerant-api-*.jar" || {
	echo "Celerant API JAR for $TAG was not found in $DIR" >&2
	exit 1
}

api=$(find "$DIR" -maxdepth 1 -type f -name "celerant-api-26.3-${TAG#v}.jar" | head -n1)
[[ -n "$api" ]] || api=$(find "$DIR" -maxdepth 1 -type f -name 'celerant-api-*.jar' ! -name '*-sources*' | head -n1)

if [[ -n "${GITHUB_ENV:-}" ]]; then
	echo "LOCAL_CELERANT_API=$api" >> "$GITHUB_ENV"
fi
echo "Celerant API: $api"
