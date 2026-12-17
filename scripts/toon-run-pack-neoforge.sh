#!/usr/bin/env bash
# Usage: CELERANT_VISUAL_VRM=/path/to/model.vrm scripts/toon-run-pack-neoforge.sh /path/to/pack.zip
set -eu

zip=$(realpath -e "${1:?Provide the path to a single ShaderPack ZIP}")
[[ -f "$zip" && "${zip,,}" == *.zip ]]
export CELERANT_VISUAL_VRM
CELERANT_VISUAL_VRM=$(realpath -e "${CELERANT_VISUAL_VRM:?Set the VRM path}")
[[ -f "$CELERANT_VISUAL_VRM" && "${CELERANT_VISUAL_VRM,,}" == *.vrm ]]

cd -- "$(dirname -- "$0")/.."
gradle_args=(-PlocalMcgltfApi="${LOCAL_MCGLTF_API:-$HOME/.celerant/mcgltf/mcgltf-api-26.3-26.3-2.5.0.jar}"
  -PlocalMcgltfCommon="${LOCAL_MCGLTF_COMMON:-$HOME/.celerant/mcgltf/mcgltf-common-26.3-26.3-2.5.0.jar}"
  -PlocalMcgltfNeoForge="${LOCAL_MCGLTF_NEOFORGE:-$HOME/.celerant/mcgltf/MCglTF-NeoForge-26.3-2.5.0.jar}"
  -PirisRuntime=true
  "-PshaderPack=$zip")

scripts/toon-preflight.sh
mkdir -p build/toon-evidence
archive=$(mktemp -d "build/toon-evidence/neoforge-$(basename "${zip%.*}")-XXXXXXXX")
mkdir -- "$archive/source"
ln -s -- "$zip" "$archive/source/"
status=0
systemd-run --user --scope -p MemoryHigh=9G -p MemoryMax=10G -p MemorySwapMax=0 -- \
  env JAVA_TOOL_OPTIONS="-Xmx3G ${CELERANT_JAVA_OPTS:-}" CELERANT_VISUAL_VRM="$CELERANT_VISUAL_VRM" \
  CELERANT_TOON_STYLE="${CELERANT_TOON_STYLE:-}" \
  xvfb-run -a -s '-screen 0 1280x720x24' \
  ./gradlew :neoforge:runClientGameTest --no-daemon --max-workers=1 "${gradle_args[@]}" || status=$?

run_dir=neoforge/runs/clientGameTest
for artifact in screenshots logs; do
  if [[ -e "$run_dir/$artifact" ]]; then
    cp -a -- "$run_dir/$artifact" "$archive/"
  fi
done
printf 'Evidence: %s/%s\n' "$PWD" "$archive"
exit "$status"
