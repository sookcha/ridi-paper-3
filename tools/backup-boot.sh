#!/usr/bin/env bash
# Read the connected Paper 3's boot and recovery from temporary TWRP.
set -euo pipefail
if [[ $# != 2 ]]; then
    echo "Usage: $0 RECOVERY_ADB_SERIAL NEW_HOST_DIRECTORY" >&2
    exit 2
fi
adb=(adb -s "$1")
dest=$2
shell() { "${adb[@]}" shell "$1" | tr -d '\r'; }
[[ $(shell 'id -u') == 0 ]] || { echo 'Expected root recovery ADB' >&2; exit 1; }
[[ -n $(shell 'getprop ro.twrp.version') ]] || { echo 'Expected temporary TWRP' >&2; exit 1; }
[[ $(shell 'cat /sys/class/block/mmcblk0/size') == 15273600 ]] || {
    echo 'eMMC size does not match the connected Paper 3' >&2; exit 1;
}
umask 077
mkdir -- "$dest"
for spec in 'boot 1 12224' 'recovery 2 65536'; do
    read -r name partition sectors <<< "$spec"
    block="mmcblk0p$partition"
    [[ $(shell "cat /sys/class/block/$block/size") == "$sectors" ]] || {
        echo "Unexpected partition size: $block" >&2; exit 1;
    }
    tmp="$dest/$name.img.partial"
    "${adb[@]}" exec-out "cat /dev/block/$block" > "$tmp"
    [[ $(wc -c < "$tmp") == $((sectors * 512)) ]] || {
        echo "Incomplete $name backup" >&2; exit 1;
    }
    [[ $(head -c 8 "$tmp") == 'ANDROID!' ]] || {
        echo "Unexpected $name partition signature" >&2; exit 1;
    }
    mv -- "$tmp" "$dest/$name.img"
done
(cd -- "$dest" && sha256sum boot.img recovery.img > SHA256SUMS && sha256sum -c SHA256SUMS)
