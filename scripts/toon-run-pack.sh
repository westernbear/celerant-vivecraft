#!/usr/bin/env bash
# Usage: CELERANT_VISUAL_VRM=/path/to/model.vrm scripts/toon-run-pack.sh /path/to/pack.zip
set -eu

zip=$(realpath -e "${1:?Provide the path to a single ShaderPack ZIP}")
[[ -f "$zip" && "${zip,,}" == *.zip ]]
export CELERANT_VISUAL_VRM
CELERANT_VISUAL_VRM=$(realpath -e "${CELERANT_VISUAL_VRM:?Set the VRM path}")
[[ -f "$CELERANT_VISUAL_VRM" && "${CELERANT_VISUAL_VRM,,}" == *.vrm ]]

cd -- "$(dirname -- "$0")/.."
gradle_args=()
for loader in Api Common Fabric; do
  local_jar="LOCAL_MCGLTF_${loader^^}"
  if [[ -n "${!local_jar:-}" ]]; then
    gradle_args+=("-PlocalMcgltf${loader}=${!local_jar}")
  fi
done
if [[ -n "${LOCAL_MCGLTF:-}" ]]; then
  gradle_args+=("-PlocalMcgltf=$LOCAL_MCGLTF")
fi

scripts/toon-preflight.sh
mkdir -p build/toon-evidence
archive=$(mktemp -d "build/toon-evidence/$(basename "${zip%.*}")-XXXXXXXX")
mkdir -- "$archive/source"
ln -s -- "$zip" "$archive/source/"
export CELERANT_SHADERPACK_DIR="$PWD/$archive/source"
status=0
systemd-run --user --scope -p MemoryHigh=9G -p MemoryMax=10G -p MemorySwapMax=0 -- \
  env JAVA_TOOL_OPTIONS=-Xmx3G CELERANT_TOON_STYLE="${CELERANT_TOON_STYLE:-}" xvfb-run -a -s '-screen 0 1280x720x24' \
  ./gradlew :fabric:runClientGameTest --no-daemon --max-workers=1 "${gradle_args[@]}" || status=$?

run_dir=fabric/build/run/clientGameTest
for artifact in celerant-shaderpack-matrix.tsv logs/latest.log screenshots; do
  if [[ -e "$run_dir/$artifact" && "$run_dir/$artifact" -nt "$archive/source" ]]; then
    cp -a -- "$run_dir/$artifact" "$archive/"
  fi
done
printf 'Evidence: %s/%s\n' "$PWD" "$archive"
if [[ "$status" -eq 0 && ! -s "$archive/celerant-shaderpack-matrix.tsv" ]]; then
  echo 'ShaderPack run did not produce a matrix report.' >&2
  status=1
fi
exit "$status"
