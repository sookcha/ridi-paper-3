#!/usr/bin/env bash
# Recreate android-oreo/ from upstream: INO-33's pinned Oreo manifest, minus the
# RIDI device/patch/sd-tools projects (android/local_manifests/), plus one patch
# per changed project (android/patches/, listed with its base in
# android/patches.txt). Each patched project gets a local branch "e60qu0".
#
# android-oreo/ is a repo-tool checkout of ~600 projects, so it is not a git
# submodule; the manifest repo and commit below pin it instead.
set -euo pipefail
root=$(cd -- "$(dirname -- "$0")/.." && pwd)
top="$root/android-oreo"
manifest_url=https://github.com/INO-33/ridi-paper-pro.git
manifest_branch=checkpoint-20261016
manifest_rev=823ee4653f1611885cba34039cc1a468f9ef8da2	# "Pin checkpoint 2026-12-04"

command -v repo >/dev/null || { echo "install the repo tool first" >&2; exit 2; }
mkdir -p "$top"
cd "$top"
[[ -d .repo ]] || repo init -u "$manifest_url" -b "$manifest_branch" -m default.xml
got=$(git -C .repo/manifests rev-parse HEAD)
[[ $got == "$manifest_rev" ]] || {
    echo "manifest is at $got, expected $manifest_rev (upstream branch moved?)" >&2; exit 1; }
mkdir -p .repo/local_manifests
cp "$root"/android/local_manifests/*.xml .repo/local_manifests/
repo sync -c --no-tags -j"${JOBS:-8}"

while read -r path base _; do
    patch="$root/android/patches/${path//\//_}.patch"
    if git -C "$path" rev-parse -q --verify refs/heads/e60qu0 >/dev/null; then
        echo "skip $path (branch e60qu0 exists)"; continue
    fi
    git -C "$path" checkout -q -b e60qu0 "$base"
    git -C "$path" apply --index --binary "$patch"
    git -C "$path" -c user.name="E60QU0 port" -c user.email=e60qu0@localhost \
        commit -q -m "E60QU0 port changes" -m "From ridipaper-port android/patches."
    echo "patched $path"
done < "$root/android/patches.txt"

"$root/tools/install-bison-wrapper.sh"
