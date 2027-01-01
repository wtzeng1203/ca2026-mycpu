#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# The decoding rules, the decode table, the golden model and version 3 of the
# retire log must be committed before the first hardware that decodes or aligns
# 16-bit instructions (Rvc.scala, Aligner.scala).
#
# Usage: scripts/density/check_order.sh [<revision>]   (default: HEAD)

set -euo pipefail
cd "$(dirname "$0")/../.."
rev=${1:-HEAD}

if [ "$(git rev-parse --is-shallow-repository)" = true ]; then
    echo "check_order: FAIL: a shallow clone does not have the whole history" >&2
    exit 1
fi

# first <file> [<text>]: the commit that added the file, or the one that first put the text in it
first() {
    if [ $# = 1 ]; then
        git log --no-renames --diff-filter=A --format=%H "$rev" -- "$1" | tail -n 1
    else
        git log --no-renames -S"$2" --format=%H "$rev" -- "$1" | tail -n 1
    fi
}

common=common/src/main/scala/mycpu/common
hardware=()
for name in Rvc Aligner; do
    commit=$(first "*/$name.scala")
    if [ -n "$commit" ]; then
        hardware+=("$name:$commit")
        echo "  $name.scala first appears in $(git log -1 --format='%h (%ad)' --date=iso "$commit")"
    fi
done

failed=0
# check <what> <file> [<text>]
check() {
    local what=$1 commit item
    shift
    commit=$(first "$@")
    if [ -z "$commit" ]; then
        echo "  FAIL    $what: not committed ($1)"
        failed=1
        return
    fi
    for item in "${hardware[@]}"; do
        if [ "$commit" = "${item#*:}" ] || ! git merge-base --is-ancestor "$commit" "${item#*:}"; then
            echo "  FAIL    $what: ${commit:0:7} is not before ${item%%:*}.scala"
            failed=1
            return
        fi
    done
    echo "  OK      $what: $(git log -1 --format='%h (%ad)' --date=iso "$commit")"
}

check "the decoding rules" docs/rvc/rules.md
check "the derived counts" docs/rvc/counts.md
check "the decode table" docs/rvc/classes.csv
check "the decoder of the model" $common/AsmX.scala "def decode16"
check "the golden model" $common/Iss.scala "cext: Cext"
check "the reader of the retire log" $common/RetireLog.scala "uop"
check "the writer of the retire log" sim/main.cpp "SIM_HAS_UOP"

[ $failed = 0 ] || { echo "check_order: FAIL" >&2; exit 1; }
if [ ${#hardware[@]} = 0 ]; then
    echo "check_order: OK: everything is committed, and there is no hardware decoder or aligner yet"
else
    echo "check_order: OK: everything was committed before the hardware"
fi
