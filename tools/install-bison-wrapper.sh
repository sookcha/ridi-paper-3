#!/usr/bin/env bash
# Oreo's prebuilt bison is i386; this host has no 32-bit loader. Run the same
# binary through the checksum-verified i386 runtime in host-compat/i386.
# Idempotent; rerun after every repo sync.
set -euo pipefail
root=$(cd -- "$(dirname -- "$0")/.." && pwd)
dir="$root/android-oreo/prebuilts/misc/linux-x86/bison"
if [[ ! -e "$dir/bison.i386" ]]; then
    file -L "$dir/bison" | grep -q 'ELF 32-bit' || { echo "unexpected $dir/bison" >&2; exit 1; }
    mv "$dir/bison" "$dir/bison.i386"
fi
cat > "$dir/bison" <<'WRAP'
#!/bin/sh
here=$(cd "$(dirname "$0")" && pwd)
lib="$here/../../../../../host-compat/i386/usr/lib/i386-linux-gnu"
exec "$lib/ld-linux.so.2" --library-path "$lib" "$here/bison.i386" "$@"
WRAP
chmod +x "$dir/bison"
