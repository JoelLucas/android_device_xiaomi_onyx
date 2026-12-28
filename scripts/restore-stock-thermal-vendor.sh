#!/bin/bash
# Restore only the stock thermal files removed from the matching OS3 vendor tree.
set -euo pipefail
top="${1:?Android source root required}"
vendor="$top/vendor/xiaomi/onyx"
device="$top/device/xiaomi/onyx"
patch="$device/patches/0005-Restore-stock-thermal-vendor-build-rules.patch"
list="$device/patches/0005-thermal-vendor-files.list"
source_rev=15be0c6054ada87faa20c4b7a8bbb7784b37c9ba
[[ -d "$vendor" && -s "$patch" && -s "$list" ]]
mapfile -t files < "$list"
[[ ${#files[@]} -eq 113 ]]
missing=()
for file in "${files[@]}"; do
    case "$file" in
        proprietary/odm/etc/thermal-*.conf|proprietary/vendor/bin/mi_thermald|proprietary/vendor/etc/init/hw/init.mi_thermald.rc|proprietary/vendor/etc/init/init_thermal-engine-v2.rc|proprietary/vendor/etc/thermal-map.conf|proprietary/vendor/etc/thermald-devices.conf) ;;
        *) echo "[onyx] Unexpected thermal path: $file" >&2; exit 1 ;;
    esac
    [[ ! -L "$vendor/$file" ]] || { echo "[onyx] Thermal symlink requires review: $file" >&2; exit 1; }
    [[ -s "$vendor/$file" ]] || missing+=("$file")
done
rules_ready=false
if git -C "$vendor" apply --reverse --check "$patch" 2>/dev/null; then
    rules_ready=true
elif ! git -C "$vendor" apply --check "$patch"; then
    # A newer vendor tree may already contain its own complete stock thermal rules.
    if [[ ${#missing[@]} -eq 0 ]] &&
        grep -q 'name: "mi_thermald"' "$vendor/Android.bp" &&
        grep -q 'proprietary/vendor/etc/init/hw/init.mi_thermald.rc:' "$vendor/onyx-vendor.mk"; then
        echo "[onyx] Stock thermal stack already present"
        exit 0
    fi
    echo "[onyx] Stock thermal vendor patch incompatible; no files changed" >&2
    exit 1
fi
if [[ ${#missing[@]} -gt 0 ]]; then
    # Fetch the exact previous revision from the owner's public vendor repo only
    # when a shallow checkout lacks it. Never switch the branch or reset files.
    if ! git -C "$vendor" cat-file -e "$source_rev^{commit}" 2>/dev/null; then
        git -C "$vendor" fetch --no-tags https://gitlab.com/JoelLucas/proprietary_vendor_xiaomi_onyx.git "$source_rev"
    fi
    for file in "${missing[@]}"; do
        [[ ! -e "$vendor/$file" ]] || { echo "[onyx] Existing empty thermal file: $file" >&2; exit 1; }
        git -C "$vendor" cat-file -e "$source_rev:$file"
    done
    git -C "$vendor" restore --source="$source_rev" --worktree -- "${missing[@]}"
fi
if [[ "$rules_ready" == false ]]; then
    git -C "$vendor" apply "$patch"
fi
for file in "${files[@]}"; do
    [[ -s "$vendor/$file" ]] || { echo "[onyx] Missing restored thermal file: $file" >&2; exit 1; }
done
echo "[onyx] Stock thermal daemon and profiles available"
