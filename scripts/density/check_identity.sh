#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# With CEXT=none the emitted circuits of T4 and T5 must equal those of the base
# commit, byte for byte.
#
# Usage: scripts/density/check_identity.sh

set -euo pipefail
cd "$(dirname "$0")/../.."

failed=0
# check <task directory> <model> <base file>
check() {
    local out=build/$2/gen/SimTop.sv base=results/density/$3
    make -s -C "$1" verilator CEXT=none VARIANT=Forward
    if cmp "$out" "$base"; then
        echo "  OK      $out equals $base"
    else
        failed=1
    fi
}
check 4-pipeline t4-forward base-SimTop-t4.sv
check 5-soc t5-forward base-SimTop.sv
[ $failed = 0 ] || { echo "check_identity: FAIL: CEXT=none changes the circuit" >&2; exit 1; }
