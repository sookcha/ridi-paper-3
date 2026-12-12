#!/usr/bin/env bash
set -euo pipefail
root=$(cd -- "$(dirname -- "$0")/.." && pwd)
# Upstream INO-33/ridi-paper-pro-linux-kernel, kept unmodified. Each build
# resets a worktree of it at the pinned commit and adds only our E60QU0 files
# and patches (kernel/), so shared drivers stay exactly upstream.
upstream="$root/sources/ridi-paper-pro-linux-kernel"
upstream_rev=09b6ac31491ce63778a91ce29f459ea8788eaa92	# checkpoint 2026-12-04
kernel="$root/artifacts/kernel-tree"
toolchain="$root/sources/arm-linux-androideabi-4.9/bin"
out="$root/artifacts/kernel"
# ANDROID=1: headless Android bring-up kernel (adb over configfs/FunctionFS,
# E-Ink and suspend still off), built in its own tree so probe outputs remain.
android=${ANDROID:-0}
if [[ $android == 1 ]]; then
    # With DISPLAY_PROBE_BACKUP: Android display + Wi-Fi DT, calibrated from
    # that backup's HWCFG. Without it: headless. Never the rail/probe tests.
    [[ -z ${RAIL_PROBE_BACKUP:-} && ${DISPLAY_RUNTIME_PROBE:-0} != 1 ]] || {
        echo 'ANDROID=1 does not build the diagnostic rail/runtime probes.' >&2; exit 2; }
    out="$root/artifacts/kernel-android"
fi
mkdir -p "$out"
if [[ ! -e $kernel/.git ]]; then
    git -C "$upstream" worktree prune
    git -C "$upstream" worktree add -q --detach "$kernel" "$upstream_rev"
fi
git -C "$kernel" checkout -q --detach -f "$upstream_rev"
git -C "$kernel" clean -q -fdx
# Build in the pinned reference tree without changing the Paper Pro device tree.
dts=imx6sl-e60qu0-ramprobe
if [[ -n ${DISPLAY_PROBE_BACKUP:-} && -n ${RAIL_PROBE_BACKUP:-} ]]; then
    echo 'Choose either rail cycle or Mode0 display test, not both.' >&2
    exit 2
fi
if [[ -n ${DISPLAY_PROBE_BACKUP:-} ]]; then
    options=(--mode0-overlay "$root/kernel/e60qu0-mode0-test.dtsi")
    [[ ${DISPLAY_RUNTIME_PROBE:-0} == 1 ]] && options+=(--runtime-probe)
    [[ $android == 1 ]] && options+=(--android "$root/kernel/e60qu0-android.dtsi")
    python3 "$root/tools/rail-test-dts.py" "$DISPLAY_PROBE_BACKUP" \
        "$root/kernel/$dts.dts" "$kernel/arch/arm/boot/dts/$dts.dts" "${options[@]}"
elif [[ -n ${RAIL_PROBE_BACKUP:-} ]]; then
    python3 "$root/tools/rail-test-dts.py" "$RAIL_PROBE_BACKUP" \
        "$root/kernel/$dts.dts" "$kernel/arch/arm/boot/dts/$dts.dts"
else
    install -m644 "$root/kernel/$dts.dts" "$kernel/arch/arm/boot/dts/$dts.dts"
fi
install -m644 "$root/kernel/sy7636-e60qu0-probe.c" "$kernel/drivers/misc/"
patches=("$root/kernel/0002-sy7636-logic-probe-build.patch")
[[ -z ${DISPLAY_PROBE_BACKUP:-} ]] || patches+=("$root/kernel/0001-epdc-e60qu0-timings.patch")
[[ -z ${DISPLAY_PROBE_BACKUP:-} || $android != 1 ]] || patches+=("$root/kernel/0003-epdc-e60qu0-android-runtime.patch")
[[ -z ${DISPLAY_PROBE_BACKUP:-} || $android != 1 ]] || patches+=("$root/kernel/0004-epdc-e60qu0-plain-path.patch")
[[ $android != 1 ]] || patches+=("$root/kernel/0005-lm3630a-e60qu0-swap-color-banks.patch")
[[ $android != 1 ]] || patches+=("$root/kernel/0007-epdc-e60qu0-collision-mask.patch")
[[ $android != 1 ]] || patches+=("$root/kernel/0008-rfkill-gpio-of-match.patch")
[[ $android != 1 ]] || patches+=("$root/kernel/0009-input-kx122-accelerometer.patch")
[[ $android != 1 ]] || patches+=("$root/kernel/0010-lm3630a-ntx-io-warmth.patch")
# Debug only: EPDC collision stats and a state dump at each update timeout.
[[ ${EPDC_DEBUG:-0} != 1 ]] || patches+=("$root/kernel/debug-epdc-timeout-dump.patch")
for patch in "${patches[@]}"; do
    git -C "$kernel" apply "$patch"
done
kmake=(make -C "$kernel" O="$out" ARCH=arm CROSS_COMPILE="$toolchain/arm-linux-androideabi-" \
    CC="$toolchain/real-arm-linux-androideabi-gcc" HOSTCFLAGS='-Wall -Wmissing-prototypes -Wstrict-prototypes -O2 -fomit-frame-pointer -fcommon')
if [[ ${1:-} == --dtb-only ]]; then
    [[ -z ${DISPLAY_PROBE_BACKUP:-} ]] || { echo 'Mode0 requires a full rebuild.' >&2; exit 2; }
    [[ -s "$out/arch/arm/boot/zImage" && -s "$out/.config" ]]
    "${kmake[@]}" "$dts.dtb"
    exit
fi
"${kmake[@]}" e70q10_defconfig
# NXP busfreq requires CPU_FREQ at build time. The probe DT has no CPU regulator.
# Leave suspend and E-Ink off during the first handoff.
"$kernel/scripts/config" --file "$out/.config" \
    --set-str LOCALVERSION '-e60qu0-ramprobe' --disable LOCALVERSION_AUTO \
    --disable CPU_IDLE --disable SUSPEND --disable WLAN \
    --disable KERNEL_LZO --enable KERNEL_GZIP \
    --disable FB_MXC_EINK_PANEL --disable FB_MXC_EINK_V2_PANEL \
    --enable E60QU0_SY7636_LOGIC_PROBE \
    --enable BLK_DEV_INITRD --enable RD_GZIP --enable DEVTMPFS --enable TMPFS
if [[ $android == 1 ]]; then
    # Keep the Paper Pro Android gadget stack (configfs, FunctionFS for adbd).
    "$kernel/scripts/config" --file "$out/.config" --set-str LOCALVERSION '-e60qu0-android' \
        --enable USB_CONFIGFS --enable USB_CONFIGFS_F_FS --enable USB_CONFIGFS_UEVENT \
        --disable USB_G_SERIAL
    # PM step 2: CPU idle (also provides the 2P5 dummy regulator for VBUS wake).
    "$kernel/scripts/config" --file "$out/.config" --enable CPU_IDLE
    # KX122 accelerometer for screen rotation (kernel/0009).
    "$kernel/scripts/config" --file "$out/.config" --enable INPUT_KX122
    # PM step 5: suspend to RAM with Android wakelocks/autosleep (Paper Pro values).
    "$kernel/scripts/config" --file "$out/.config" \
        --enable SUSPEND --enable PM_SLEEP --enable PM_AUTOSLEEP \
        --enable PM_WAKELOCKS --set-val PM_WAKELOCKS_LIMIT 0 --disable PM_WAKELOCKS_GC \
        --enable PM_DEBUG --enable PM_SLEEP_DEBUG
    # eMMC install: the stock bootloader loads the boot image from p1 (6 MiB,
    # the EPDC waveform follows at sector 14336), so the kernel must be small.
    # XZ, and no drivers for hardware this reader does not have.
    "$kernel/scripts/config" --file "$out/.config" \
        --disable KERNEL_GZIP --enable KERNEL_XZ \
        --disable SOUND --disable BT --disable MEDIA_USB_SUPPORT --disable DRM \
        --disable CAN --disable NFS_FS --disable INPUT_TABLET --disable INPUT_JOYSTICK \
        --disable SCSI --disable USB_STORAGE --disable KALLSYMS_ALL --disable FTRACE \
        --disable MAC80211 --disable MTD --disable USB_NET_DRIVERS \
        --disable MEDIA_CAMERA_SUPPORT --disable MEDIA_RC_SUPPORT --disable V4L_PLATFORM_DRIVERS \
        --disable MEDIA_SUBDRV_AUTOSELECT --disable F2FS_FS --disable UDF_FS --disable NTFS_FS \
        --disable JFFS2_FS --disable UBIFS_FS
    # The stock bootloader boots p1 with its own bootargs; extend them with what
    # Android needs (fastboot boot passes these too; duplicates are harmless).
    "$kernel/scripts/config" --file "$out/.config" --enable CMDLINE_EXTEND \
        --disable CMDLINE_FROM_BOOTLOADER \
        --set-str CMDLINE 'androidboot.hardware=E60QU0'
else
    "$kernel/scripts/config" --file "$out/.config" --disable USB_CONFIGFS --enable USB_G_SERIAL
fi
if [[ -n ${DISPLAY_PROBE_BACKUP:-} ]]; then
    "$kernel/scripts/config" --file "$out/.config" \
        --enable FB_MXC_EINK_PANEL --disable FRAMEBUFFER_CONSOLE --disable LOGO
fi
"${kmake[@]}" olddefconfig
"${kmake[@]}" -j"${JOBS:-8}" zImage "$dts.dtb"
