#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Compare docs/rvc/classes.csv with the disassembler of GNU binutils.

Usage: scripts/density/rvc_objdump.py

Two checks, for every legal, hint and sequence row:
  1. objdump shows the halfword as the instruction and operands of `asm`.
  2. objdump shows each word of `expansion` as the base instruction that the
     rule for `asm` asks for.

objdump writes two groups in another way. Each row of them is still compared,
with the text given in LIMITS. CROSS is the prefix of the tools.
"""

import csv
import os
import re
import subprocess
import sys
from collections import Counter

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
TABLE = os.path.join(ROOT, "docs", "rvc", "classes.csv")
WORK = os.path.join(ROOT, "build", "density", "rvc_objdump")
RISCV = os.environ.get("RISCV") or os.path.expanduser("~/riscv/toolchain")
CROSS = os.environ.get("CROSS") or os.path.join(RISCV, "bin", "riscv-none-elf-")

MARCH = "rv32imc_zcb_zcmp"
SAVED = [f"s{i}" for i in range(12)]
JUMPS = ("c.j", "c.jal", "c.beqz", "c.bnez", "jal", "beq", "bne")

LIMITS = {
    "c.nop": "-M no-aliases writes c.nop as c.addi with zero",
    "Zbb": f"{MARCH} has no Zbb, so the row is checked with {MARCH}_zbb",
}


def disassemble(name, words, size, march):
    """The text of each word, with spaces between operands and offsets in jumps."""
    source, obj = (os.path.join(WORK, name + end) for end in (".s", ".o"))
    with open(source, "w") as f:
        f.write(".text\n")
        f.writelines(f".{size}byte {w:#x}\n" for w in words)
    subprocess.run([CROSS + "as", f"-march={march}", "-o", obj, source], check=True)
    # .2byte marks its bytes as data, which only -D disassembles
    command = [CROSS + "objdump", "-D", "-j", ".text", "-M", "no-aliases", obj]
    output = subprocess.run(command, check=True, capture_output=True, text=True).stdout
    texts = []
    for line in output.splitlines():
        found = re.match(r"\s*([0-9a-f]+):\s+[0-9a-f]+\s*\t(.*)", line)
        if not found:
            continue
        pc = int(found[1], 16)
        fields = re.sub(r"\s*[<#].*", "", found[2]).replace(",", " ").split()
        if fields[0] in JUMPS:  # an address; the distance wraps at 32 bits
            fields[-1] = str((int(fields[-1], 16) - pc + 2**31) % 2**32 - 2**31)
        texts.append(" ".join(fields))
    if len(texts) != len(words):
        sys.exit(f"rvc_objdump: {name}: {len(texts)} lines for {len(words)} words")
    return texts


def base_texts(asm):
    """The base instructions of a compressed one, by the rules of docs/rvc/rules.md."""
    name, _, rest = asm.partition(" ")
    if name.startswith("cm."):
        return micro_operations(name, rest)
    op, args = name[2:], rest.split()
    a = args[0] if args else ""
    b = args[1] if len(args) > 1 else ""
    special = {
        "addi4spn": f"addi {a} sp {args[-1] if args else ''}",
        "lwsp": f"lw {a} {b}",
        "swsp": f"sw {a} {b}",
        "nop": f"addi zero zero {a or 0}",
        "li": f"addi {a} zero {b}",
        "lui": f"lui {a} {b}",
        "addi16sp": f"addi sp sp {b}",
        "j": f"jal zero {a}",
        "jal": f"jal ra {a}",
        "beqz": f"beq {a} zero {b}",
        "bnez": f"bne {a} zero {b}",
        "jr": f"jalr zero 0({a})",
        "jalr": f"jalr ra 0({a})",
        "mv": f"add {a} zero {b}",
        "zext.b": f"andi {a} {a} 255",
        "not": f"xori {a} {a} -1",
        "sext.b": f"sext.b {a} {a}",
        "sext.h": f"sext.h {a} {a}",
        "zext.h": f"zext.h {a} {a}",
        "ebreak": "ebreak",
        "slli64": f"slli {a} {a} 0x0",
        "srli64": f"srli {a} {a} 0x0",
        "srai64": f"srai {a} {a} 0x0",
    }
    if op in special:
        return [special[op]]
    if "(" in b:  # a load or store
        return [f"{op} {a} {b}"]
    return [f"{op} {a} {a} {b}"]


def micro_operations(name, rest):
    """Rules Z1 to Z8, from the register list and the stack adjustment that objdump shows."""
    if name in ("cm.mvsa01", "cm.mva01s"):
        r1, r2 = rest.split()
        if name == "cm.mvsa01":
            return [f"addi {r1} a0 0", f"addi {r2} a1 0"]
        return [f"addi a0 {r1} 0", f"addi a1 {r2} 0"]
    regs, adjust = re.fullmatch(r"\{ra ?(.*)\} (-?\d+)", rest).groups()
    saved = SAVED[: int(regs.split("s")[-1]) + 1] if regs else []
    order = ["ra"] + saved  # from the lowest address up
    top = 0 if name == "cm.push" else int(adjust)
    at = {reg: top - 4 * (len(order) - i) for i, reg in enumerate(order)}
    move = f"addi sp sp {adjust}"
    down = saved[::-1]
    if name == "cm.push":
        return [f"sw {reg} {at[reg]}(sp)" for reg in down + ["ra"]] + [move]
    texts = [f"lw {reg} {at[reg]}(sp)" for reg in ["ra"] + down] + [move]
    if name == "cm.popretz":
        texts.append("addi a0 zero 0")
    if name != "cm.pop":
        texts.append("jalr zero 0(ra)")
    return texts


def main():
    if len(sys.argv) != 1:
        sys.exit(__doc__)
    os.makedirs(WORK, exist_ok=True)
    with open(TABLE, newline="") as f:
        rows = [r for r in csv.DictReader(f) if r["class"] in ("legal", "hint", "sequence")]
    zbb = ("c.sext.b", "c.sext.h", "c.zext.h")
    problems, limited = [], Counter()

    # 1. The halfwords
    codes = [int(r["halfword"], 16) for r in rows]
    shown = disassemble("halfwords", codes, 2, MARCH)
    shown_zbb = disassemble("halfwords-zbb", codes, 2, MARCH + "_zbb")
    for row, text, text_zbb in zip(rows, shown, shown_zbb):
        name, want = row["asm"].split()[0], row["asm"]
        if name == "c.nop":
            limited["c.nop"] += 1
            want = f"c.addi zero {(want.split() + ['0'])[1]}"
        elif name in zbb:
            limited["Zbb"] += 1
            if text != f".insn 2 0x{row['halfword']}":
                problems.append(f"{row['halfword']}: without Zbb, objdump shows {text}")
            text = text_zbb
        if text != want:
            problems.append(f"{row['halfword']}: table {want}, objdump {text}")

    # 2. The expansions
    words = [(r, int(w, 16)) for r in rows for w in r["expansion"].split()]
    wanted = [text for r in rows for text in base_texts(r["asm"])]
    if len(words) != len(wanted):
        problems.append(f"{len(words)} words in the expansions, {len(wanted)} by the rules")
    shown = disassemble("expansions", [w for _, w in words], 4, "rv32im_zbb")
    for (row, word), want, text in zip(words, wanted, shown):
        if text != want:
            problems.append(f"{row['halfword']}: {word:08x} is {text}, the rule is {want}")

    for group, count in limited.items():
        print(f"  LIMIT   {count} rows: {LIMITS[group]}")
    if problems:
        print("\n".join(problems[:20]), file=sys.stderr)
        sys.exit(f"rvc_objdump: FAIL: {len(problems)} differences")
    print(f"rvc_objdump: OK: {len(rows)} halfwords and {len(words)} expanded words, 0 differences")


if __name__ == "__main__":
    main()
