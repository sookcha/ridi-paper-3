#!/system/bin/sh
# Runs ON the reader, from the development microSD system (RAM-booted with
# fastboot), as root. Installs the user build into the internal eMMC using
# the stock RIDI partition table unchanged:
#   p5 vendor, p6 system, p4 data (formatted), p7 cache (formatted), p1 boot.
#   p2 recovery: TWRP, only with "recovery" (stock RIDI recovery is in the
#   full backup, stock/emmc-full).
# Never touched: the bootloader area before p1, the waveform/logo areas
# between p1 and p2, p8 /device (factory data), p9 misc.
# Two phases, so the eMMC system is test-booted (fastboot boot) before the
# bootloader's own boot partition changes:
#   emmc-install.sh system   vendor, system, data, cache
#   emmc-install.sh update   vendor, system (keeps data and cache)
#   emmc-install.sh boot     p1 only
#   emmc-install.sh recovery p2 only (twrp-e60qu0.img)
# Files expected in this script's folder: MD5SUMS and, for "system",
# system.raw.gz vendor.raw.gz; for "boot", boot-emmc.img. Image sizes are
# checked on the PC before pushing. Restore: stock/emmc-full/RESTORE.txt.
set -e
cd "$(dirname "$0")"
D=mmcblk0
B=/dev/block/$D
fail() { echo "ABORT: $*"; exit 1; }

# 1. This is the internal eMMC of this reader, with the stock layout.
[ "$(cat /sys/block/$D/size)" = 15273600 ] || fail "eMMC size"
readlink /sys/block/$D | grep -q 219c000.usdhc || fail "not the internal controller"
expect="1:2048:12224 2:38912:65536 4:3211221:12029612 5:106498:786416 6:894962:1236993 7:2134003:1048577 8:3184628:16368 9:3203044:8176"
for e in $expect; do
    n=${e%%:*}; r=${e#*:}; start=${r%%:*}; size=${r#*:}
    [ "$(cat /sys/block/$D/${D}p$n/start)" = "$start" ] || fail "p$n start"
    [ "$(cat /sys/block/$D/${D}p$n/size)" = "$size" ] || fail "p$n size"
done

# 2. Nothing on the eMMC is in use; the running system is from the card.
grep -q "^$B" /proc/mounts && fail "an eMMC partition is mounted"
grep -E " /system " /proc/mounts | grep -q -E 'mmcblk1|2194000' || fail "system is not from the card"

# 3. Files intact.
md5sum -c MD5SUMS || fail "checksum"

case "$1" in
system)
    stop
    for n in 4 5 6 7; do blockdev --setrw ${B}p$n; done
    echo "vendor -> p5";  zcat vendor.raw.gz | dd of=${B}p5 bs=1048576
    echo "system -> p6";  zcat system.raw.gz | dd of=${B}p6 bs=1048576
    echo "format data p4";  mke2fs -F -q -t ext4 -b 4096 -L data ${B}p4
    echo "format cache p7"; mke2fs -F -q -t ext4 -b 4096 -L cache ${B}p7
    ;;
update)
    # A newer build over an installed one: vendor and system only; data
    # (settings, Wi-Fi networks, books) and cache stay.
    for n in 5 6; do blockdev --setrw ${B}p$n; done
    echo "vendor -> p5";  zcat vendor.raw.gz | dd of=${B}p5 bs=1048576
    echo "system -> p6";  zcat system.raw.gz | dd of=${B}p6 bs=1048576
    ;;
boot)
    [ "$(stat -c %s boot-emmc.img)" -le 6291456 ] || fail "boot image larger than 6 MiB"
    blockdev --setrw ${B}p1
    echo "boot -> p1";    dd if=boot-emmc.img of=${B}p1 bs=4096
    ;;
recovery)
    [ "$(stat -c %s twrp-e60qu0.img)" -le $((65536 * 512)) ] || fail "recovery image larger than p2"
    blockdev --setrw ${B}p2
    echo "TWRP -> p2";    dd if=twrp-e60qu0.img of=${B}p2 bs=4096
    ;;
*) fail "usage: $0 system|update|boot|recovery" ;;
esac
echo s > /proc/sysrq-trigger
echo WRITTEN
