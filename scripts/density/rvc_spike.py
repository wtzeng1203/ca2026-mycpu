#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Compare docs/rvc/classes.csv with Spike: does each halfword trap or execute?

Usage: scripts/density/rvc_spike.py

Runs rvc_spike.S, which executes each of the 49,152 halfwords that are not
long, and compares the result with the column of the same extensions. The
specification asks for the zcmp column; c and zcb are checked as well.

CROSS is the prefix of the tools and SPIKE the simulator (fetch-spike.sh).
"""

import csv
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
TABLE = os.path.join(ROOT, "docs", "rvc", "classes.csv")
WORK = os.path.join(ROOT, "build", "density", "rvc_spike")
RISCV = os.environ.get("RISCV") or os.path.expanduser("~/riscv/toolchain")
CROSS = os.environ.get("CROSS") or os.path.join(RISCV, "bin", "riscv-none-elf-")
SPIKE = os.environ.get("SPIKE") or os.path.join(ROOT, "externals", "riscv-isa-sim", "build", "spike")

ISAS = {
    "c": "rv32imc_zicsr",
    "zcb": "rv32imc_zicsr_zcb",
    "zcmp": "rv32imc_zicsr_zcb_zcmp",
}
OUTCOMES = {0: "not run", 1: "trap", 2: "execute", 3: "unexpected trap"}

# Halfwords where Spike and the table may differ: {halfword: section and reason}
EXCEPTIONS = {}


def build():
    elf = os.path.join(WORK, "rvc_spike.elf")
    command = [CROSS + "gcc", "-march=rv32im_zicsr_zifencei", "-mabi=ilp32", "-nostdlib", "-static"]
    command += ["-Wl,-n,--no-warn-rwx-segments", "-Ttext=0x80000000", "-o", elf]
    subprocess.run(command + [os.path.join(HERE, "rvc_spike.S")], check=True)
    return elf


def run(elf, cext):
    """What Spike does with each halfword."""
    path = os.path.join(WORK, f"{cext}.sig")
    command = [SPIKE, "-m0x80000000:0x400000", f"--isa={ISAS[cext]}"]
    command += [f"+signature={path}", "+signature-granularity=4", elf]
    try:
        code = subprocess.run(command, timeout=300).returncode
    except subprocess.TimeoutExpired:
        sys.exit(f"rvc_spike: {cext}: Spike does not finish")
    if code:
        sys.exit(f"rvc_spike: {cext}: Spike exits with {code}")
    with open(path) as f:  # one little-endian word per line
        data = b"".join(bytes.fromhex(line.strip())[::-1] for line in f)
    return [OUTCOMES[b] for b in data]


def main():
    if len(sys.argv) != 1:
        sys.exit(__doc__)
    if not os.access(SPIKE, os.X_OK):
        sys.exit(f"rvc_spike: {SPIKE} not found (scripts/density/fetch-spike.sh)")
    os.makedirs(WORK, exist_ok=True)
    with open(TABLE, newline="") as f:
        rows = [r for r in csv.DictReader(f) if r["class"] != "long"]
    elf = build()
    failed = False
    for cext in ISAS:
        outcome = run(elf, cext)
        if len(outcome) != 1 << 16:
            sys.exit(f"rvc_spike: {cext}: {len(outcome)} results")
        problems, listed = [], 0
        for row in rows:
            code = row["halfword"]
            spike = outcome[int(code, 16)]
            if spike == row[cext]:
                continue
            if code in EXCEPTIONS:
                listed += 1
                print(f"  LIMIT   {code}: {EXCEPTIONS[code]}")
            else:
                problems.append(f"{code} {row['class']} {row['asm']}: table {row[cext]}, Spike {spike}")
        executed = sum(outcome[int(r["halfword"], 16)] == "execute" for r in rows)
        if problems:
            failed = True
            print("\n".join(problems[:20]), file=sys.stderr)
        state = f"FAIL: {len(problems)} differences" if problems else "OK: 0 differences"
        print(f"rvc_spike: {cext}: {state}, {len(rows)} halfwords, {executed} execute, {listed} listed exceptions")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
