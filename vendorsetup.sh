# Automatically apply the SystemUI traceName visibility fix.
onyx_apply_systemui_trace_patch() {
    local top
    top="$(gettop)" || return 1

    local framework="$top/frameworks/base"
    local patch="$top/device/xiaomi/onyx/patches/0001-Fix-SystemUI-traceName-visibility.patch"
    local tile="$framework/packages/SystemUI/src/com/android/systemui/qs/panels/ui/compose/infinitegrid/Tile.kt"

    # Skip when the framework is unavailable.
    if [[ ! -d "$framework" ]]; then
        echo "[onyx] Framework not found, skipping SystemUI patch"
        return 0
    fi

    # Skip when the target file does not exist.
    if [[ ! -f "$tile" ]]; then
        echo "[onyx] SystemUI target not found, skipping patch"
        return 0
    fi

    # Check whether the fix is already present.
    if grep -qE '^[[:space:]]*internal[[:space:]]+val[[:space:]]+TileViewModel\.traceName' "$tile"; then
        echo "[onyx] SystemUI traceName fix already applied"
        return 0
    fi

    # Check whether the ROM requires this fix.
    if ! grep -qE '^[[:space:]]*private[[:space:]]+val[[:space:]]+TileViewModel\.traceName' "$tile"; then
        echo "[onyx] SystemUI traceName fix not required"
        return 0
    fi

    # Verify that the patch exists.
    if [[ ! -s "$patch" ]]; then
        echo "[onyx] WARNING: SystemUI patch file not found"
        return 0
    fi

    # Check whether the patch is already applied.
    if git -C "$framework" apply --reverse --check "$patch" 2>/dev/null; then
        echo "[onyx] SystemUI patch already applied"
        return 0
    fi

    # Apply the patch if compatible.
    if git -C "$framework" apply --check "$patch" 2>/dev/null; then
        if git -C "$framework" apply "$patch"; then
            echo "[onyx] SystemUI traceName patch applied successfully"
            return 0
        else
            echo "[onyx] ERROR: Failed to apply SystemUI patch"
            return 1
        fi
    fi

    # Do not interrupt environment setup on incompatible ROMs.
    echo "[onyx] WARNING: SystemUI patch incompatible with current framework"
    echo "[onyx] Skipping patch to avoid modifying incompatible sources"

    return 0
}

# Run automatically when vendorsetup.sh is sourced.
onyx_apply_systemui_trace_patch

# Clean up function after execution.
unset -f onyx_apply_systemui_trace_patch

# Disable Evolution X DuckRKP without changing Android's native RKP.
onyx_disable_duck_rkp() {
    local top framework rel origin src
    top="$(gettop)" || return 1
    framework="$top/frameworks/base"
    [[ -d "$framework" ]] || return 0

    # Find the tracked DuckRKP manager without assuming a branch or commit hash.
    rel="$(git -C "$framework" ls-files -- ':(glob)services/**/DuckRkpManager.java')" || return 1
    [[ -n "$rel" ]] || return 0
    if [[ "$rel" == *$'\n'* ]]; then
        echo "[onyx] Multiple DuckRKP managers found; skipping" >&2
        return 1
    fi
    src="$framework/$rel"
    [[ -f "$src" && ! -L "$src" ]] || return 1

    # Audit the introducing commit, but never revert commits while sourcing.
    origin="$(git -C "$framework" log --follow --diff-filter=A -1 --format=%H HEAD -- "$rel" 2>/dev/null)" || origin=""
    if [[ -n "$origin" ]] && git -C "$framework" rev-parse --verify --quiet "${origin}^" >/dev/null; then
        printf '[onyx] DuckRKP source introduced by: %s\n' "$origin"
    else
        echo "[onyx] DuckRKP source found; introducing commit not verified"
    fi

    python3 - "$src" <<'PY'
from pathlib import Path
import sys

path = Path(sys.argv[1])
src = path.read_bytes()
edits = (
    (b"public final class DuckRkpManager {\n",
     b"    private static final boolean ONYX_DISABLE_DUCK_RKP = true;\n"),
    (b"        mOnChanged = onChanged;\n",
     b"        if (ONYX_DISABLE_DUCK_RKP) return;\n"),
    (b"    private void requestSchedule() {\n",
     b"        if (ONYX_DISABLE_DUCK_RKP) return;\n"),
    (b"    private boolean isEnabled() {\n",
     b"        if (ONYX_DISABLE_DUCK_RKP) return false;\n"),
)

if all(src.count(anchor + extra) == 1 for anchor, extra in edits):
    print("[onyx] DuckRKP already disabled")
    sys.exit(0)

# Require the known manager behavior before editing a fork.
checks = (
    b'mWorker.execute(this::load);',
    b'mLoaded = true;',
    b'state.putBoolean("available", mLoaded &&',
    b'Settings.Secure.SPOOF_DUCK_RKP_ENABLED',
    b'if (!mLoaded || !isEnabled()',
)
if (
    b"ONYX_DISABLE_DUCK_RKP" in src
    or any(src.count(anchor) != 1 for anchor, _ in edits)
    or any(check not in src for check in checks)
):
    sys.exit("[onyx] Incompatible DuckRKP source; no changes made")

for anchor, extra in edits:
    src = src.replace(anchor, anchor + extra, 1)
path.write_bytes(src)
print("[onyx] Evolution X DuckRKP disabled")
PY
}

onyx_disable_duck_rkp || echo "[onyx] WARNING: DuckRKP was not disabled" >&2
unset -f onyx_disable_duck_rkp

# Fix SnapAlloc compilation with newer libc++ toolchains.
onyx_apply_snapalloc_atomic_fix() {
    local top header
    top="$(gettop)" || return 0
    header="$top/hardware/qcom-caf/sm8750/display/core/snapalloc/SnapAllocCore.h"

    [[ -f "$header" ]] || return 0
    grep -q 'std::atomic' "$header" || return 0
    if grep -qE '^[[:space:]]*#[[:space:]]*include[[:space:]]*<atomic>' "$header"; then
        return 0
    fi

    python3 - "$header" <<'ONYX_ATOMIC_PY'
import re
import sys
from pathlib import Path
p = Path(sys.argv[1])
s = p.read_text()
s, n = re.subn(r'(?m)^#include', '#include <atomic>\n#include', s, count=1)
if n == 1:
    p.write_text(s)
    print('[onyx] SnapAlloc atomic header fix applied')
else:
    print('[onyx] SnapAlloc header incompatible; skipping')
ONYX_ATOMIC_PY
    return 0
}

onyx_apply_snapalloc_atomic_fix
unset -f onyx_apply_snapalloc_atomic_fix

# Onyx: show the fast charging label only up to 90% on Evolution X.
onyx_apply_fast_charge_indication_patch() {
    local top framework patch
    top="$(gettop)" || return 0
    framework="$top/frameworks/base"
    patch="$top/device/xiaomi/onyx/patches/0002-Limit-fast-charging-indication-to-90-percent.patch"

    [[ -d "$framework" && -s "$patch" ]] || return 0
    if git -C "$framework" apply --reverse --check "$patch" 2>/dev/null; then
        return 0
    fi
    if git -C "$framework" apply --check "$patch" 2>/dev/null; then
        git -C "$framework" apply "$patch" || return 1
        echo "[onyx] Fast charging indication limited to 90%"
    else
        echo "[onyx] Fast charging indication patch incompatible; skipped"
    fi
}

onyx_apply_fast_charge_indication_patch || echo "[onyx] WARNING: Fast charging indication patch failed" >&2
unset -f onyx_apply_fast_charge_indication_patch

# Preserve normal VINTF checking for the custom Onyx Android 16 GKI release.
onyx_apply_xing_perf_vintf_patch() {
    local top kernel vintf patch
    top="$(gettop)" || return 0
    kernel="$top/kernel/xiaomi/sm8735"
    vintf="$top/system/libvintf"
    patch="$top/device/xiaomi/onyx/patches/0003-Recognize-Xing-Perf-GKI-release-in-VINTF.patch"

    [[ -f "$kernel/Makefile" && -d "$vintf" && -s "$patch" ]] || return 0
    grep -qx 'VERSION = 6' "$kernel/Makefile" &&
        grep -qx 'PATCHLEVEL = 12' "$kernel/Makefile" &&
        grep -qx 'SUBLEVEL = 123' "$kernel/Makefile" &&
        grep -qx 'CONFIG_LOCALVERSION="-Xing_Perf"' "$kernel/arch/arm64/configs/vendor/onyx_perf.config" || return 0

    if git -C "$vintf" apply --reverse --check "$patch" 2>/dev/null; then
        echo "[onyx] Xing_Perf kernel FCM recognition already applied"
    elif git -C "$vintf" apply --check "$patch" 2>/dev/null; then
        git -C "$vintf" apply "$patch" || return 1
        echo "[onyx] Xing_Perf kernel FCM recognition applied"
    else
        echo "[onyx] WARNING: Xing_Perf VINTF patch incompatible; skipped" >&2
        return 1
    fi

    # Confirm both the host and device fixes before invalidating generated files.
    git -C "$vintf" apply --reverse --check "$patch" || return 1

    # Only invalidate the exact failed Onyx check in the standard build output.
    # Other products, kernel configs and all source files are left untouched.
    local out="$top/out" stale_log
    [[ -z "${OUT_DIR_COMMON_BASE:-}" || -n "${OUT_DIR:-}" ]] || return 0
    [[ -z "${OUT_DIR:-}" || "$OUT_DIR" == out || "$OUT_DIR" == "$out" ]] || return 0
    [[ -d "$out" && ! -L "$out" ]] || return 0

    stale_log="$out/target/product/onyx/obj/PACKAGING/check_vintf_all_intermediates/check_vintf_compatible.log"
    if [[ -f "$stale_log" ]] && grep -Fq 'No kernel entry found for kernel version 6.12 at kernel FCM version 202404' "$stale_log"; then
        rm -f -- "$out/host/linux-x86/bin/checkvintf" "$stale_log" || return 1
        echo "[onyx] Invalidated previous failed VINTF check; build will regenerate it"
    fi
}

onyx_apply_xing_perf_vintf_patch || echo "[onyx] WARNING: Check kernel FCM before building" >&2
unset -f onyx_apply_xing_perf_vintf_patch

# Install the product-selectable matrix for the full DroidSpaces experiment.
# The upstream base config is never changed; other products use it unchanged.
onyx_apply_droidspaces_vintf_patch() {
    local top kernel configs patch base migration
    top="$(gettop)" || return 0
    kernel="$top/kernel/xiaomi/sm8735"
    configs="$top/kernel/configs"
    patch="$top/device/xiaomi/onyx/patches/0004-Select-experimental-DroidSpaces-kernel-requirements.patch"
    migration="$top/device/xiaomi/onyx/patches/0004a-Migrate-DroidSpaces-matrix-genrule.patch"
    base="$configs/b/android-6.12/android-base.config"

    [[ -f "$kernel/Makefile" ]] || return 0
    grep -qx 'VERSION = 6' "$kernel/Makefile" &&
        grep -qx 'PATCHLEVEL = 12' "$kernel/Makefile" &&
        grep -qx 'SUBLEVEL = 123' "$kernel/Makefile" &&
        grep -qx 'CONFIG_LOCALVERSION="-Xing_Perf"' "$kernel/arch/arm64/configs/vendor/onyx_perf.config" &&
        grep -qx 'CONFIG_SYSVIPC=y' "$kernel/arch/arm64/configs/gki_defconfig" &&
        grep -qx 'CONFIG_IP6_NF_NAT=y' "$kernel/arch/arm64/configs/gki_defconfig" || return 0

    if [[ ! -s "$patch" || ! -f "$base" ]] ||
        ! grep -qx '# CONFIG_SYSVIPC is not set' "$base" ||
        ! grep -qx '# CONFIG_IP6_NF_NAT is not set' "$base"; then
        echo "[onyx] ERROR: Experimental DroidSpaces matrix source incompatible" >&2
        return 1
    fi

    if git -C "$configs" apply --reverse --check "$patch" 2>/dev/null; then
        echo "[onyx] Experimental DroidSpaces matrix already available"
    elif git -C "$configs" apply --check "$patch" 2>/dev/null; then
        git -C "$configs" apply "$patch" || return 1
        echo "[onyx] Experimental DroidSpaces matrix installed for Onyx only"
    elif [[ -s "$migration" ]] && git -C "$configs" apply --check "$migration" 2>/dev/null; then
        git -C "$configs" apply "$migration" || return 1
        echo "[onyx] Experimental DroidSpaces genrule migrated"
    else
        echo "[onyx] ERROR: Experimental DroidSpaces matrix patch incompatible" >&2
        return 1
    fi
    git -C "$configs" apply --reverse --check "$patch"
}

onyx_apply_droidspaces_vintf_patch || echo "[onyx] WARNING: Check DroidSpaces matrix before building" >&2
unset -f onyx_apply_droidspaces_vintf_patch

# A fresh clone does not populate the pinned KernelSU Next gitlink.
# Never change an already checked-out submodule or switch its revision.
onyx_init_kernelsu_next() {
    local top kernel module expected actual status url
    top="$(gettop)" || return 0
    kernel="$top/kernel/xiaomi/sm8735"
    module="$kernel/KernelSU-Next"
    [[ -f "$kernel/.gitmodules" ]] || return 0

    expected="$(git -C "$kernel" ls-files --stage -- KernelSU-Next | awk '$1 == "160000" && $3 == "0" {print $2}')" || return 1
    [[ "$expected" =~ ^[a-f0-9]{40}$ ]] || return 0
    url="$(git -C "$kernel" config -f .gitmodules --get submodule.KernelSU-Next.url)" || return 1
    [[ "$url" == "https://github.com/KernelSU-Next/KernelSU-Next.git" ]] || return 0
    [[ "$(readlink "$kernel/drivers/kernelsu")" == "../KernelSU-Next/kernel" ]] || return 0

    status="$(git -C "$kernel" submodule status -- KernelSU-Next)" || return 1
    if [[ "$status" == -* ]]; then
        git -C "$kernel" submodule update --init --recursive -- KernelSU-Next || return 1
    fi

    actual="$(git -C "$module" rev-parse HEAD)" || return 1
    [[ "$actual" == "$expected" && -f "$module/kernel/Kbuild" ]] || {
        echo "[onyx] KernelSU Next checkout differs from the pinned revision; not modified" >&2
        return 1
    }
}

onyx_init_kernelsu_next || echo "[onyx] WARNING: KernelSU Next submodule not ready; check before building" >&2
unset -f onyx_init_kernelsu_next

# Restore the matching stock thermal daemon and profiles if the vendor tree
# still contains the old thermal-engine-only removal.
onyx_restore_stock_thermal() {
    local top
    top="$(gettop)" || return 1
    bash "$top/device/xiaomi/onyx/scripts/restore-stock-thermal-vendor.sh" "$top"
}
onyx_restore_stock_thermal || echo "[onyx] ERROR: Stock thermal stack unavailable; fix vendor before building" >&2
unset -f onyx_restore_stock_thermal

# Do not let vendor's namespace import order resolve the generic Xiaomi
# ITouchFeature ABI when the ROM provides it. Bind only the Onyx service to
# the device-local interface; no other vendor dependencies are changed.
onyx_apply_touchfeature_namespace_fix() {
    local top vendor patch
    top="$(gettop)" || return 0
    vendor="$top/vendor/xiaomi/onyx"
    patch="$top/device/xiaomi/onyx/patches/0006-Resolve-Onyx-touchfeature-AIDL-namespace.patch"

    [[ -f "$top/hardware/xiaomi/interfaces/xiaomi/hw/touchfeature/aidl/Android.bp" ]] || return 0
    [[ -f "$vendor/Android.bp" && -s "$patch" ]] || return 1
    if git -C "$vendor" apply --reverse --check "$patch" 2>/dev/null; then
        echo "[onyx] Touchfeature uses the device-local AIDL interface"
    elif git -C "$vendor" apply --check "$patch" 2>/dev/null; then
        git -C "$vendor" apply "$patch" || return 1
        echo "[onyx] Touchfeature vendor dependency scoped to Onyx"
    else
        echo "[onyx] ERROR: Touchfeature vendor namespace patch incompatible" >&2
        return 1
    fi
}

onyx_apply_touchfeature_namespace_fix || echo "[onyx] WARNING: Check touchfeature AIDL dependency before building" >&2
unset -f onyx_apply_touchfeature_namespace_fix
