#!/usr/bin/env bash
# CI uses a real X11 window on Xvfb with Mesa's Vulkan CPU driver.
set -euo pipefail
loader=${1:?Usage: run-client-gametest.sh fabric|neoforge [Gradle arguments]}
shift
case "$loader" in
  fabric|neoforge) ;;
  *) echo "Unknown loader: $loader" >&2; exit 2 ;;
esac

export SDL_VIDEO_DRIVER=x11 LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe
# Mesa changed the manifest filename in a Noble point update.
if [[ -z "${VK_DRIVER_FILES:-}" ]]; then
  VK_DRIVER_FILES=$(dpkg-query -L mesa-vulkan-drivers | awk '/\/lvp_icd([.][^/]*)?[.]json$/ && !found { print; found=1 }')
fi
export VK_DRIVER_FILES
unset VK_ICD_FILENAMES

test -r "$VK_DRIVER_FILES" || { echo "Mesa Lavapipe ICD not found: $VK_DRIVER_FILES" >&2; exit 1; }
# An explicit usable runtime directory avoids default failures in Vulkan WSI tools.
xruntime=$(mktemp -d)
trap 'rm -rf -- "$xruntime"' EXIT
export XDG_RUNTIME_DIR="$xruntime"
if [[ "$loader" == neoforge ]]; then
  # FML opens an OpenGL loading window before the Vulkan game window. CI uses neither it nor GLX.
  mkdir -p neoforge/runs/clientGameTest/config
  fml_config=neoforge/runs/clientGameTest/config/fml.toml
  if [[ -f "$fml_config" ]] && grep -q '^earlyWindowControl\s*=' "$fml_config"; then
    sed -i 's/^earlyWindowControl\s*=.*/earlyWindowControl = false/' "$fml_config"
  else
    printf 'earlyWindowControl = false\n' >> "$fml_config"
  fi
fi
xvfb-run -a -s '-screen 0 1280x720x24 -nolisten tcp' bash -euo pipefail -c '
  timeout 30s vulkaninfo --summary | tee "$XDG_RUNTIME_DIR/vulkan.txt"
  grep -q VK_KHR_surface "$XDG_RUNTIME_DIR/vulkan.txt"
  grep -Eq "VK_KHR_(xcb|xlib)_surface" "$XDG_RUNTIME_DIR/vulkan.txt"
  grep -Eq "llvmpipe|lavapipe" "$XDG_RUNTIME_DIR/vulkan.txt"
  loader="$1"
  shift
  exec timeout --kill-after=20s 15m ./gradlew ":${loader}:runClientGameTest" --no-daemon --stacktrace \
    --max-workers=1 -PciGraphicsBackend=vulkan "$@"
' celerant-xvfb "$loader" "$@"
