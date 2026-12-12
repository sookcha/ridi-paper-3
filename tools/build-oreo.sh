#!/usr/bin/env bash
# Host-only Android build. No adb, fastboot, block devices, or media writes.
set -euo pipefail
root=$(cd -- "$(dirname -- "$0")/.." && pwd)
export RIDI_WORKSPACE="$root"
export ANDROID_BUILD_TOP="$root/android-oreo"
export RIDI_HOST_COMPAT="$root/host-compat"
support="$ANDROID_BUILD_TOP/ridi-build-support"
export JAVA_HOME="$support/host-tools/jdk8-local/usr/lib/jvm/java-8-openjdk-amd64"
export RIDI_ANDROID8_TOOL_BIN="$support/host-tools/android8-bin"
export LD_LIBRARY_PATH="$RIDI_HOST_COMPAT/lib/x86_64-linux-gnu:$RIDI_HOST_COMPAT/usr/lib/x86_64-linux-gnu${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
export E70Q10_LUNCH=e60qu0_bringup-eng
export E70Q10_OUT_DIR="$root/artifacts/oreo-out"
export E70Q10_BUILD_JOBS="${JOBS:-8}"
# Jack's installer looks up keytool on PATH; this JDK ships it in jre/bin.
export PATH="$JAVA_HOME/jre/bin:$PATH"
# zip/unzip extracted from signed Ubuntu packages; see host-compat/amd64/SOURCE.txt.
export PATH="$PATH:$RIDI_HOST_COMPAT/amd64/usr/bin"
export JACK_HOME="$E70Q10_OUT_DIR/jack-server"
export JACK_CLIENT_SETTING="$E70Q10_OUT_DIR/jack-settings"
mkdir -p "$E70Q10_OUT_DIR" "$ANDROID_BUILD_TOP/device/ridi/e60qu0"
rsync -a --delete "$root/android-device/e60qu0/" "$ANDROID_BUILD_TOP/device/ridi/e60qu0/"
# Newer host curl breaks jack-admin's first-start check; apply once per sync.
jack_patch="$root/tools/jack-admin-curl8.patch"
if ! patch -d "$ANDROID_BUILD_TOP/prebuilts/sdk" -p1 -R -s -f --dry-run < "$jack_patch" >/dev/null; then
    patch -d "$ANDROID_BUILD_TOP/prebuilts/sdk" -p1 -s < "$jack_patch"
fi
"$root/tools/install-bison-wrapper.sh"
# Paper 3 framebuffer geometry for gralloc/HWC (RIDI_EPD_PANEL := e60qu0).
geo_patch="$root/tools/oreo-e60qu0-epd-geometry.patch"
if ! git -C "$ANDROID_BUILD_TOP/vendor/nxp-opensource/imx" apply --reverse --check "$geo_patch" 2>/dev/null; then
    git -C "$ANDROID_BUILD_TOP/vendor/nxp-opensource/imx" apply "$geo_patch"
fi
mode=${1:-check}
[[ $# == 0 ]] || shift
exec "$root/tools/oreo/build_android8.sh" "$mode" "$@"
