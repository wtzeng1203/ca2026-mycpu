#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Build the benchmarks for every ISA and compiler setting, and write their code
# sizes to results/density/sizes.csv.
#
# Usage: scripts/density/sizes.sh [<out.csv>]
#
#   text        size of .text in bytes (runtime, libc and libgcc included)
#   insns       instructions inside function symbols
#   rvc_insns   those of insns that are 16 bits long
#
# Fails when a text size differs from the baseline table of the specification,
# or when an RV32IM build holds a 16-bit instruction.

set -euo pipefail
cd "$(dirname "$0")/../.."

out=${1:-results/density/sizes.csv}
cross=${CROSS:-${RISCV:-$HOME/riscv/toolchain}/bin/riscv-none-elf-}
build=$PWD/build/sizes

im=rv32im_zicsr
c=rv32imc_zicsr
zcb=rv32imc_zicsr_zcb
zcmp=rv32imc_zicsr_zcb_zcmp
nsw="-O2 -fno-shrink-wrap-separate"
align="-Os -falign-functions=4 -falign-jumps=4 -falign-labels=4 -falign-loops=4"

# count <elf>: prints "insns,rvc_insns". Data in .text is outside every function
# symbol, so counting inside the symbols leaves it out.
count() {
    python3 -c '
import re, subprocess, sys
cross, elf = sys.argv[1:]
run = lambda *a: subprocess.run(a, check=True, capture_output=True, text=True).stdout
spans = []
for line in run(cross + "readelf", "-sW", elf).splitlines():
    f = line.split()
    if len(f) == 8 and f[3] == "FUNC" and int(f[2], 0) > 0:
        start = int(f[1], 16)
        spans.append((start, start + int(f[2], 0)))
insns = rvc = 0
for line in run(cross + "objdump", "-d", "-j", ".text", elf).splitlines():
    m = re.match(r"\s*([0-9a-f]+):\t([0-9a-f]+)\s", line)
    if m and any(a <= int(m[1], 16) < b for a, b in spans):
        insns += 1
        rvc += len(m[2]) == 4
print(f"{insns},{rvc}")
' "$cross" "$1"
}

# text <elf>: the size of .text
text() { "${cross}size" -A "$1" | awk '$1 == ".text" { print $2 }'; }

failed=0
# row <arch> <opt> <flags> <expected dhrystone> <duremark> <qrcode-table>
row() {
    local arch=$1 opt=$2 flags=$3 gf elf bench size insns want
    local -A expected=([dhrystone]=$4 [duremark]=$5 [qrcode]=$6)
    for gf in table bitwise; do
        make -s -C software dhrystone duremark qrcode PLATFORM=mycpu ARCH="$arch" QR_GF=$gf \
            STUDENT_CFLAGS="$flags" CROSS="$cross" BUILD="$build/$opt-$gf" > /dev/null
        for bench in dhrystone duremark qrcode; do
            # only the QR encoder depends on QR_GF
            [ $gf = table ] || [ $bench = qrcode ] || continue
            elf=$build/$opt-$gf/sw/mycpu/$arch/$bench.elf
            size=$(text "$elf")
            insns=$(count "$elf")
            echo "$bench,$([ $bench = qrcode ] && echo $gf || echo -),$arch,$opt,$size,$insns" >> "$tmp"
            want=${expected[$bench]}
            if [ $gf = table ] && [ "$size" != "$want" ]; then
                echo "sizes: $bench $arch $opt: .text is $size, the baseline is $want" >&2
                failed=1
            fi
            if [ "$arch" = $im ] && [ "${insns#*,}" != 0 ]; then
                echo "sizes: $bench $arch $opt: ${insns#*,} compressed instructions" >&2
                failed=1
            fi
        done
    done
}

mkdir -p "$build" "$(dirname "$out")"
tmp=$(mktemp "$build/sizes.XXXXXX")
trap 'rm -f "$tmp"' EXIT
echo "benchmark,qr_gf,arch,opt,text,insns,rvc_insns" > "$tmp"

row $im   O2      -O2      9036 10060 12124
row $c    O2      -O2      6788  7600  9320
row $zcb  O2      -O2      6672  7420  9156
row $zcmp O2      -O2      6656  7420  9148
row $zcmp O2nsw   "$nsw"   6356  7228  8800
row $im   Os      -Os      6860  7688  8664
row $c    Os      -Os      5040  5628  6496
row $zcb  Os      -Os      4992  5548  6404
row $zcmp Os      -Os      4608  5264  6040
row $zcmp Osalign "$align" 4740  5456  6276

[ $failed = 0 ] || { echo "sizes: FAIL, $out is not written" >&2; exit 1; }
cp "$tmp" "$out"
echo "sizes: wrote $out ($(($(wc -l < "$out") - 1)) rows), every baseline size matches"
