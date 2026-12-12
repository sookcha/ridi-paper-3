#!/usr/bin/env bash
set -euo pipefail
root=$(cd -- "$(dirname -- "$0")/.." && pwd)
obj="$root/artifacts/kernel"
src="$root/sources/ridi-paper-pro-linux-kernel"
gcc="$root/sources/arm-linux-androideabi-4.9/bin/real-arm-linux-androideabi-gcc"
if [[ $# != 2 ]]; then
    echo "Usage: $0 PAPER3_LEGACY_BOOT_IMAGE OUTPUT_IMAGE" >&2
    exit 2
fi
dtb="$obj/arch/arm/boot/dts/imx6sl-e60qu0-ramprobe.dtb"
[[ -s "$obj/arch/arm/boot/zImage" && -s "$dtb" ]]
if grep -aFq 'ridi,mode0-only' "$dtb"; then
    : "${DISPLAY_PROBE_BACKUP:?Set DISPLAY_PROBE_BACKUP to the private stock backup for this reader}"
else
    [[ -z ${DISPLAY_PROBE_BACKUP:-} ]] || { echo 'DTB does not contain the Mode0 probe.' >&2; exit 2; }
fi
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
runtime=()
if grep -aFq 'ridi,runtime-probe' "$dtb"; then
    make -s -C "$src" O="$obj" ARCH=arm headers_install
    runtime=(-DE60_RUNTIME_PROBE -I "$obj/usr/include")
fi
"$gcc" -nostdlib -static -fno-builtin -fno-stack-protector -Wall -Wextra -Werror \
    -std=gnu99 -Os -march=armv7-a -marm -mfloat-abi=soft -Wl,-e,_start \
    -I "$src/arch/arm/include/uapi" "${runtime[@]}" "$root/kernel/ramprobe.c" -o "$tmp/init"
printf '%s\n' 'dir /dev 0755 0 0' 'dir /proc 0755 0 0' 'dir /sys 0755 0 0' 'dir /probe-sd 0755 0 0' \
    'nod /dev/console 0600 0 0 c 5 1' "file /init $tmp/init 0755 0 0" > "$tmp/layout"
if [[ -n ${DISPLAY_PROBE_BACKUP:-} ]]; then
    python3 "$root/tools/stage-waveform.py" "$DISPLAY_PROBE_BACKUP" "$tmp"
    printf '%s\n' 'dir /lib 0755 0 0' 'dir /lib/firmware 0755 0 0' \
        'dir /lib/firmware/imx 0755 0 0' 'dir /lib/firmware/imx/epdc 0755 0 0' \
        "file /lib/firmware/imx/epdc/epdc_ED060KH7C1.fw $tmp/lib/firmware/imx/epdc/epdc_ED060KH7C1.fw 0644 0 0" >> "$tmp/layout"
fi
"$obj/usr/gen_init_cpio" -t 1 "$tmp/layout" | gzip -n > "$tmp/ramdisk.cpio.gz"
python3 "$root/tools/bootimg.py" "$1" --pack "$obj/arch/arm/boot/zImage" \
    "$dtb" "$tmp/ramdisk.cpio.gz" "$2"
