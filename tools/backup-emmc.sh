#!/bin/bash
# Read-only backup of the reader's internal eMMC (mmcblk0) over adb.
#
# The device's toybox tools use 32-bit offsets: dd skip= and losetup -o past
# 2 GiB read nothing or wrap to the start of the disk. So the disk is read
# straight through (the kernel keeps the 64-bit position) and split on the PC.
# Verification: exact byte count, and the PC's sha256 of the stream must equal
# the sha256 the device computes in its own separate pass.
#
# Output: stock/emmc-full/pieces/NNN.zst (512 MiB each, in order), the two eMMC
# hardware boot areas, SHA256 files and RESTORE.txt.
set -u -o pipefail
s=${ADB_SERIAL:-E60QU0RAMBOOT}
out=$(cd "$(dirname "$0")/.." && pwd)/stock/emmc-full
a() { adb -s "$s" "$@"; }

sectors=$(a shell cat /sys/block/mmcblk0/size | tr -d '\r')
[ "$sectors" = 15273600 ] || { echo "ABORT: unexpected eMMC size '$sectors'"; exit 1; }
total=$((sectors * 512))

rm -rf "$out.tmp"; mkdir -p "$out.tmp/pieces"; cd "$out.tmp"

for p in mmcblk0boot0 mmcblk0boot1; do
    a exec-out "cat /dev/block/$p" > $p.img || exit 1
    [ "$(stat -c %s $p.img)" = 4194304 ] || { echo "ABORT: $p short"; exit 1; }
done

echo "$(date +%T) streaming $total bytes"
a exec-out 'cat /dev/block/mmcblk0' \
    | tee >(sha256sum | cut -d' ' -f1 > host.sha256) >(wc -c > host.bytes) \
    | split -b 536870912 -d -a 3 --filter='zstd -T4 -3 -q -o $FILE.zst' - pieces/
sleep 2	# let the tee side processes finish writing
echo "$(date +%T) stream done: $(cat host.bytes) bytes"
[ "$(cat host.bytes)" = "$total" ] || { echo "ABORT: got $(cat host.bytes), want $total"; exit 1; }

echo "$(date +%T) device checksum pass"
dev=$(a shell 'sha256sum /dev/block/mmcblk0' | tr -d '\r' | cut -d' ' -f1)
host=$(cat host.sha256)
echo "device=$dev"; echo "host  =$host"
[ -n "$dev" ] && [ "$dev" = "$host" ] || { echo "ABORT: checksum mismatch"; exit 1; }

# The compressed pieces must decompress back to the same stream.
round=$(for f in pieces/*.zst; do zstd -dc "$f"; done | sha256sum | cut -d' ' -f1)
[ "$round" = "$host" ] || { echo "ABORT: pieces do not decompress to the stream"; exit 1; }

echo "$host  mmcblk0.img" > mmcblk0.sha256
sha256sum mmcblk0boot0.img mmcblk0boot1.img > boot-areas.sha256
cat > RESTORE.txt <<'EOF'
Full image of the internal eMMC (mmcblk0, 15273600 sectors = 7820083200 bytes),
as 512 MiB zstd pieces in order. The whole disk is the concatenation:
    for f in pieces/*.zst; do zstd -dc "$f"; done > mmcblk0.img
    sha256sum -c mmcblk0.sha256
mmcblk0boot0/1.img are the eMMC hardware boot areas (4 MiB each).
EOF
cd ..; rm -rf "$out"; mv "$out.tmp" "$out"
echo "$(date +%T) DONE, verified: $host"
