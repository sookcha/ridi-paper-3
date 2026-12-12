#!/usr/bin/env bash
# Build the RTL8821CS SDIO Wi-Fi driver (8821cs.ko) out of tree against the
# already-built Android kernel in artifacts/kernel-android. Does not modify or
# rebuild the kernel tree.
set -euo pipefail
root=$(cd -- "$(dirname -- "$0")/.." && pwd)
kernel="$root/artifacts/kernel-tree"	# built by tools/build-kernel.sh (pinned upstream + E60QU0 patches)
toolchain="$root/sources/arm-linux-androideabi-4.9/bin"
out="$root/artifacts/kernel-android"
# Upstream: RIDI's stock driver in sources/linux-ridipaper (unmodified
# submodule). Build in a scratch copy with our Linux 4.9 / E60QU0 patch.
upstream="$root/sources/linux-ridipaper/drivers/net/wireless/rtl8821cs"
mod="$root/artifacts/rtl8821cs-build"
[[ -s "$out/.config" && -s "$out/Module.symvers" ]] || {
    echo "Build the kernel first: ANDROID=1 tools/build-kernel.sh" >&2; exit 2; }
kmake=(make -C "$kernel" O="$out" M="$mod" ARCH=arm CROSS_COMPILE="$toolchain/arm-linux-androideabi-"
    CC="$toolchain/real-arm-linux-androideabi-gcc")
if [[ ${1:-} == clean ]]; then rm -rf "$mod"; exit; fi
rm -rf "$mod"
cp -r "$upstream" "$mod"
# Upstream ships objects from the stock 3.0 build; never link against those.
find "$mod" \( -name '*.o' -o -name '*.ko' -o -name '*.mod.c' -o -name 'modules.order' \) -delete
patch -d "$mod" -p1 -s --no-backup-if-mismatch -i "$root/kernel/0006-rtl8821cs-e60qu0-linux-4.9.patch"
"${kmake[@]}" -j"${JOBS:-8}" modules
ko="$mod/8821cs.ko"
echo "Built $ko"
modinfo -F vermagic "$ko" 2>/dev/null || true
# Report undefined symbols the kernel does not export.
missing=$(LC_ALL=C comm -23 \
    <("$toolchain/arm-linux-androideabi-nm" -u "$ko" | awk '{print $2}' | LC_ALL=C sort -u) \
    <(awk '{print $2}' "$out/Module.symvers" | LC_ALL=C sort -u))
if [[ -n $missing ]]; then
    echo "Undefined symbols not exported by the kernel:" >&2
    echo "$missing" >&2
    exit 1
fi
echo "All undefined symbols are exported by the kernel."
install -m644 "$ko" "$root/android-device/e60qu0/prebuilt/8821cs.ko"
echo "Installed into android-device/e60qu0/prebuilt/8821cs.ko"
