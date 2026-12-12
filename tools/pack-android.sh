#!/usr/bin/env bash
# Pack the headless Android kernel (ANDROID=1 build-kernel.sh) with the Oreo
# ramdisk into a Paper 3 RAM-only image for `fastboot boot`. Never flash it.
set -euo pipefail
root=$(cd -- "$(dirname -- "$0")/.." && pwd)
obj="$root/artifacts/kernel-android"
ramdisk="${RAMDISK:-$root/artifacts/oreo-out/target/product/e60qu0/ramdisk.img}"
if [[ $# != 2 ]]; then
    echo "Usage: $0 PAPER3_LEGACY_BOOT_IMAGE OUTPUT_IMAGE" >&2
    exit 2
fi
dtb="$obj/arch/arm/boot/dts/imx6sl-e60qu0-ramprobe.dtb"
[[ -s "$obj/arch/arm/boot/zImage" && -s "$dtb" && -s "$ramdisk" ]]
grep -q '^CONFIG_LOCALVERSION="-e60qu0-android"' "$obj/.config"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
if grep -aFq 'ridi,android-runtime' "$dtb"; then
    # Display build: append this unit's checksum-verified waveform as a second
    # initramfs archive (the kernel merges concatenated cpio archives).
    : "${DISPLAY_PROBE_BACKUP:?Set DISPLAY_PROBE_BACKUP to the private stock backup for this reader}"
    python3 "$root/tools/stage-waveform.py" "$DISPLAY_PROBE_BACKUP" "$tmp"
    printf '%s\n' 'dir /lib 0755 0 0' 'dir /lib/firmware 0755 0 0' \
        'dir /lib/firmware/imx 0755 0 0' 'dir /lib/firmware/imx/epdc 0755 0 0' \
        "file /lib/firmware/imx/epdc/epdc_ED060KH7C1.fw $tmp/lib/firmware/imx/epdc/epdc_ED060KH7C1.fw 0644 0 0" \
        > "$tmp/layout"
    "$obj/usr/gen_init_cpio" -t 1 "$tmp/layout" | gzip -n > "$tmp/waveform.cpio.gz"
    cat "$ramdisk" "$tmp/waveform.cpio.gz" > "$tmp/ramdisk.cpio.gz"
    ramdisk="$tmp/ramdisk.cpio.gz"
elif grep -aEq 'ridi,(mode0-only|runtime-probe|test-single-refresh)' "$dtb"; then
    echo 'DTB enables a diagnostic panel test; rebuild with ANDROID=1.' >&2
    exit 2
fi
# SELINUX=enforcing: test the policy on a development (eng) system.
# EMMC=1: the image the stock bootloader boots from internal p1. Its own
# bootargs come first; the kernel appends CONFIG_CMDLINE (hardware name).
cmdline=()
if [[ ${EMMC:-0} == 1 ]]; then
    cmdline=(--cmdline 'rdinit=/init androidboot.hardware=E60QU0 loglevel=4')
elif [[ ${SELINUX:-permissive} == enforcing ]]; then
    cmdline=(--cmdline 'console=ttymxc0,115200 rdinit=/init androidboot.hardware=E60QU0 androidboot.selinux=enforcing androidboot.serialno=E60QU0RAMBOOT loglevel=7')
fi
python3 "$root/tools/bootimg.py" "$1" --android "${cmdline[@]}" --pack "$obj/arch/arm/boot/zImage" \
    "$dtb" "$ramdisk" "$2"
if [[ ${EMMC:-0} == 1 ]]; then
    # The stock bootloader reads p1 from sector 2048; the EPDC waveform
    # starts at sector 14336, so the image must stay under 6 MiB.
    size=$(stat -c %s "$2")
    (( size <= 12288 * 512 )) || { echo "ABORT: $size bytes does not fit p1 before the waveform" >&2; rm -f "$2"; exit 1; }
fi
