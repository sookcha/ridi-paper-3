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
# VARIANT=user: the locked internal-eMMC build, in its own output folder.
# Default eng: the development microSD build.
variant=${VARIANT:-eng}
case $variant in
    eng) export E70Q10_OUT_DIR="$root/artifacts/oreo-out" ;;
    user|userdebug) export E70Q10_OUT_DIR="$root/artifacts/oreo-out-$variant" ;;
    *) echo "VARIANT must be eng, userdebug or user" >&2; exit 2 ;;
esac
export E70Q10_LUNCH=e60qu0_bringup-$variant
# One build number for the whole run: system and vendor build.prop must carry
# the same fingerprint, or user builds warn "internal problem" at every boot.
export BUILD_NUMBER="${BUILD_NUMBER:-$(date +%Y%m%d.%H%M)}"
export E70Q10_BUILD_JOBS="${JOBS:-8}"
# Private release keys for user builds (releasekey, platform, shared, media);
# never inside the project folder.
if [[ $variant == user ]]; then
    export RIDI_E60QU0_KEY_DIR="${RIDI_E60QU0_KEY_DIR:-$HOME/.local/share/ridi8-signing/e60qu0}"
    for k in releasekey platform shared media; do
        [[ -f $RIDI_E60QU0_KEY_DIR/$k.pk8 && -f $RIDI_E60QU0_KEY_DIR/$k.x509.pem ]] || {
            echo "Missing release key $RIDI_E60QU0_KEY_DIR/$k" >&2; exit 2; }
    done
fi
# Jack's installer looks up keytool on PATH; this JDK ships it in jre/bin.
export PATH="$JAVA_HOME/jre/bin:$PATH"
# zip/unzip extracted from signed Ubuntu packages; see host-compat/amd64/SOURCE.txt.
export PATH="$PATH:$RIDI_HOST_COMPAT/amd64/usr/bin"
# One Jack server for every variant (set up once in the eng output folder).
export JACK_HOME="$root/artifacts/oreo-out/jack-server"
export JACK_CLIENT_SETTING="$root/artifacts/oreo-out/jack-settings"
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
