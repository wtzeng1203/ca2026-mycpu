#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Clone Spike at its pinned commit, build it, and run one Zcmp program on it.
#
# Usage: scripts/density/fetch-spike.sh
#
# The binary is externals/riscv-isa-sim/build/spike. Needs device-tree-compiler.

set -euo pipefail
cd "$(dirname "$0")/../.."

url=https://github.com/riscv-software-src/riscv-isa-sim
commit=135ce5c95c8fca7d62bd6e47d04a7eb5cdcd3e4e
dir=externals/riscv-isa-sim
cross=${CROSS:-${RISCV:-$HOME/riscv/toolchain}/bin/riscv-none-elf-}

command -v dtc > /dev/null || { echo "fetch-spike: dtc not found (sudo apt install device-tree-compiler)" >&2; exit 1; }
scripts/fetch-repo.sh "$url" "$commit" "$dir"
# its softfloat library is a submodule, at the commit that Spike pins
git -C "$dir" submodule --quiet update --init --depth 1

mkdir -p "$dir/build"
log=$PWD/build/logs/spike-build.log
mkdir -p "$(dirname "$log")"
echo "  BUILD   $dir/build/spike (log: ${log#"$PWD"/})"
(
    cd "$dir/build"
    [ -f Makefile ] || ../configure --prefix="$PWD/install"
    make -j"$(nproc)" spike
) > "$log" 2>&1 || { tail -n 30 "$log" | cut -c 1-200 >&2; exit 1; }

# The program must pass with Zcmp and trap without it, or it tests nothing.
elf=build/spike-smoke.elf
"${cross}gcc" -march=rv32imc_zicsr_zcb_zcmp -mabi=ilp32 -nostdlib -static -Wl,-n,--no-warn-rwx-segments \
    -Ttext=0x80000000 -o "$elf" scripts/density/spike-smoke.S
run() { rc=0; timeout 20 "$dir/build/spike" -m0x80000000:0x400000 --isa="$1" "$elf" || rc=$?; }
run rv32imc_zicsr_zcb_zcmp
[ $rc = 0 ] || { echo "fetch-spike: the Zcmp program exits with $rc, not 0" >&2; exit 1; }
run rv32imc_zicsr > /dev/null 2>&1
[ $rc = 2 ] || { echo "fetch-spike: without Zcmp the program exits with $rc, not 2 (a trap)" >&2; exit 1; }
echo "  OK      Spike $(git -C "$dir" rev-parse --short=7 HEAD): push and pop pass with Zcmp, trap without it"
