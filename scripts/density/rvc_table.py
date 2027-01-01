#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Write docs/rvc/classes.csv, the decode table of every halfword, from docs/rvc/rules.md.

Usage: scripts/density/rvc_table.py [--check]

Each of the 65,536 rows has:
  halfword    4 hex digits
  section     the section of rules.md that decides it
  class       long, legal, sequence, hint, reserved, custom or illegal
  none, c, zcb, zcmp
              execute or trap, for each CEXT. For long, execute means that the
              32-bit decoder judges the whole word.
  expansion   the 32-bit instruction, or the micro-operations in order, in hex
  asm         the instruction. A jump or branch shows its offset.

No field has a comma. The class counts must equal those of docs/rvc/counts.md,
which are worked out separately. With --check nothing is written, and the committed
table must equal the generated one.
"""

import os
import re
import sys
from collections import Counter

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
TABLE = os.path.join(ROOT, "docs", "rvc", "classes.csv")
COUNTS = os.path.join(ROOT, "docs", "rvc", "counts.md")

CEXTS = ("none", "c", "zcb", "zcmp")
CLASSES = ("long", "legal", "sequence", "hint", "reserved", "custom", "illegal")
HEADER = "halfword,section,class,none,c,zcb,zcmp,expansion,asm"

REG = (
    "zero ra sp gp tp t0 t1 t2 s0 s1 a0 a1 a2 a3 a4 a5 "
    "a6 a7 s2 s3 s4 s5 s6 s7 s8 s9 s10 s11 t3 t4 t5 t6"
).split()
X0, RA, SP, A0, A1 = 0, 1, 2, 10, 11
S = [8, 9] + list(range(18, 28))  # x-numbers of s0 to s11


# ---- Fields ----


def bits(h, hi, lo):
    """h[hi:lo]"""
    return h >> lo & (1 << hi - lo + 1) - 1


def pick(h, places):
    """Gathers scattered immediate bits: {bit of h: bit of the result}."""
    return sum((h >> src & 1) << dst for src, dst in places.items())


def signed(value, width):
    return value - (1 << width) if value >> width - 1 else value


# ---- 32-bit encoders ----


def i_type(op, f3, rd, rs1, imm):
    return (imm & 0xFFF) << 20 | rs1 << 15 | f3 << 12 | rd << 7 | op


def r_type(f7, f3, rd, rs1, rs2):
    return f7 << 25 | rs2 << 20 | rs1 << 15 | f3 << 12 | rd << 7 | 0x33


def s_type(f3, rs2, rs1, imm):
    return bits(imm, 11, 5) << 25 | rs2 << 20 | rs1 << 15 | f3 << 12 | bits(imm, 4, 0) << 7 | 0x23


def b_type(f3, rs1, rs2, imm):
    upper = bits(imm, 12, 12) << 31 | bits(imm, 10, 5) << 25
    lower = bits(imm, 4, 1) << 8 | bits(imm, 11, 11) << 7
    return upper | rs2 << 20 | rs1 << 15 | f3 << 12 | lower | 0x63


def jal(rd, imm):
    upper = bits(imm, 20, 20) << 31 | bits(imm, 10, 1) << 21 | bits(imm, 11, 11) << 20
    return upper | bits(imm, 19, 12) << 12 | rd << 7 | 0x6F


def addi(rd, rs1, imm):
    return i_type(0x13, 0, rd, rs1, imm)


def jalr(rd, rs1):
    return i_type(0x67, 0, rd, rs1, 0)


def lw(rd, rs1, imm):
    return i_type(0x03, 2, rd, rs1, imm)


def sw(rs2, rs1, imm):
    return s_type(2, rs2, rs1, imm)


# ---- Decode ----
# Each function returns (section, class, extension, expansion, asm).


def legal(section, asm, word, ext="c"):
    return section, "legal", ext, [word], asm


def hint(section, asm, word):
    return section, "hint", "c", [word], asm


def reserved(section):
    return section, "reserved", None, [], ""


def custom():
    return "27.5.2", "custom", None, [], ""


def quadrant0(h):
    f3 = bits(h, 15, 13)
    rs1 = 8 + bits(h, 9, 7)
    reg = 8 + bits(h, 4, 2)  # rd' of a load, rs2' of a store
    r, b = REG[reg], REG[rs1]
    if f3 == 0:
        imm = pick(h, {12: 5, 11: 4, 10: 9, 9: 8, 8: 7, 7: 6, 6: 2, 5: 3})
        if imm == 0:
            return reserved("27.5.2")
        return legal("27.5.2", f"c.addi4spn {r} sp {imm}", addi(reg, SP, imm))
    if f3 in (2, 6):
        imm = pick(h, {12: 5, 11: 4, 10: 3, 6: 2, 5: 6})
        if f3 == 2:
            return legal("27.3.2", f"c.lw {r} {imm}({b})", lw(reg, rs1, imm))
        return legal("27.3.2", f"c.sw {r} {imm}({b})", sw(reg, rs1, imm))
    if f3 == 4:
        kind, bit6 = bits(h, 12, 10), bits(h, 6, 6)
        byte = pick(h, {6: 0, 5: 1})
        half = pick(h, {5: 1})
        if kind == 0:
            return legal("28.12.1", f"c.lbu {r} {byte}({b})", i_type(0x03, 4, reg, rs1, byte), "zcb")
        if kind == 1 and bit6 == 0:
            return legal("28.12.2", f"c.lhu {r} {half}({b})", i_type(0x03, 5, reg, rs1, half), "zcb")
        if kind == 1:
            return legal("28.12.3", f"c.lh {r} {half}({b})", i_type(0x03, 1, reg, rs1, half), "zcb")
        if kind == 2:
            return legal("28.12.4", f"c.sb {r} {byte}({b})", s_type(0, reg, rs1, byte), "zcb")
        if kind == 3 and bit6 == 0:
            return legal("28.12.5", f"c.sh {r} {half}({b})", s_type(1, reg, rs1, half), "zcb")
        return reserved("27.8")
    return reserved("28.5")  # floating-point loads and stores


def misc_alu(h):
    """Quadrant 1, bits 15:13 = 100."""
    rd = 8 + bits(h, 9, 7)
    rs2 = 8 + bits(h, 4, 2)
    imm = bits(h, 12, 12) << 5 | bits(h, 6, 2)
    d, s = REG[rd], REG[rs2]
    op = bits(h, 11, 10)
    if op in (0, 1):
        name, top = ("c.srli", 0) if op == 0 else ("c.srai", 0x400)
        if imm >= 32:
            return custom()
        word = i_type(0x13, 5, rd, rd, top | imm)
        if imm == 0:
            return hint("27.5.2", f"{name}64 {d}", word)
        return legal("27.5.2", f"{name} {d} {imm:#x}", word)
    if op == 2:
        value = signed(imm, 6)
        return legal("27.5.2", f"c.andi {d} {value}", i_type(0x13, 7, rd, rd, value))
    kind = bits(h, 6, 5)
    if bits(h, 12, 12) == 0:
        name, f7, f3 = (("sub", 0x20, 0), ("xor", 0, 4), ("or", 0, 6), ("and", 0, 7))[kind]
        return legal("27.5.3", f"c.{name} {d} {s}", r_type(f7, f3, rd, rd, rs2))
    if kind in (0, 1):
        return reserved("27.8")  # c.subw and c.addw, RV64 only
    if kind == 2:
        return legal("28.12.12", f"c.mul {d} {s}", r_type(1, 0, rd, rd, rs2), "zcb")
    unary = bits(h, 4, 2)
    if unary == 0:
        return legal("28.12.6", f"c.zext.b {d}", i_type(0x13, 7, rd, rd, 255), "zcb")
    if unary == 1:
        return legal("28.12.7", f"c.sext.b {d}", i_type(0x13, 1, rd, rd, 0x604), "zbb")
    if unary == 2:
        return legal("28.12.8", f"c.zext.h {d}", r_type(4, 4, rd, rd, X0), "zbb")
    if unary == 3:
        return legal("28.12.9", f"c.sext.h {d}", i_type(0x13, 1, rd, rd, 0x605), "zbb")
    if unary == 4:
        return reserved("28.8")  # c.zext.w, RV64 only
    if unary == 5:
        return legal("28.12.11", f"c.not {d}", i_type(0x13, 4, rd, rd, -1), "zcb")
    return reserved("27.8")


def quadrant1(h):
    f3 = bits(h, 15, 13)
    rd = bits(h, 11, 7)
    imm = signed(bits(h, 12, 12) << 5 | bits(h, 6, 2), 6)
    if f3 == 0:
        word = addi(rd, rd, imm)
        if rd == X0:
            return legal("27.5.5", "c.nop", word) if imm == 0 else hint("27.5.5", f"c.nop {imm}", word)
        make = hint if imm == 0 else legal
        return make("27.5.2", f"c.addi {REG[rd]} {imm}", word)
    if f3 in (1, 5):
        places = {12: 11, 11: 4, 10: 9, 9: 8, 8: 10, 7: 6, 6: 7, 5: 3, 4: 2, 3: 1, 2: 5}
        offset = signed(pick(h, places), 12)
        if f3 == 1:
            return legal("27.4", f"c.jal {offset}", jal(RA, offset))
        return legal("27.4", f"c.j {offset}", jal(X0, offset))
    if f3 == 2:
        make = hint if rd == X0 else legal
        return make("27.5.1", f"c.li {REG[rd]} {imm}", addi(rd, X0, imm))
    if f3 == 3:
        if rd == SP:
            value = signed(pick(h, {12: 9, 6: 4, 5: 6, 4: 8, 3: 7, 2: 5}), 10)
            if value == 0:
                return reserved("27.5.2")
            return legal("27.5.2", f"c.addi16sp sp {value}", addi(SP, SP, value))
        if imm == 0:
            return reserved("27.5.1")
        upper = imm & 0xFFFFF
        make = hint if rd == X0 else legal
        return make("27.5.1", f"c.lui {REG[rd]} {upper:#x}", upper << 12 | rd << 7 | 0x37)
    if f3 == 4:
        return misc_alu(h)
    rs1 = 8 + bits(h, 9, 7)
    offset = signed(pick(h, {12: 8, 11: 4, 10: 3, 6: 7, 5: 6, 4: 2, 3: 1, 2: 5}), 9)
    name, base = ("c.beqz", 0) if f3 == 6 else ("c.bnez", 1)
    return legal("27.4", f"{name} {REG[rs1]} {offset}", b_type(base, rs1, X0, offset))


def push_pop(h):
    """cm.push, cm.pop, cm.popretz and cm.popret, in the order of rules Z1 to Z6."""
    section, name = {
        0x18: ("28.13.7", "cm.push"),
        0x1A: ("28.13.8", "cm.pop"),
        0x1C: ("28.13.9", "cm.popretz"),
        0x1E: ("28.13.10", "cm.popret"),
    }[bits(h, 12, 8)]
    rlist, spimm = bits(h, 7, 4), bits(h, 3, 2)
    if rlist < 4:
        return reserved("28.13.7")
    saved = S if rlist == 15 else S[: rlist - 4]
    n = len(saved) + 1
    adjust = (n * 4 + 15) // 16 * 16 + 16 * spimm
    top = 0 if name == "cm.push" else adjust  # T, relative to sp
    slots = [(reg, top - 4 * (i + 1)) for i, reg in enumerate(reversed(saved))]
    ra_slot = (RA, top - 4 * n)
    if name == "cm.push":
        adjust = -adjust
        uops = [sw(reg, SP, at) for reg, at in slots + [ra_slot]] + [addi(SP, SP, adjust)]
    else:
        uops = [lw(reg, SP, at) for reg, at in [ra_slot] + slots] + [addi(SP, SP, adjust)]
        if name == "cm.popretz":
            uops.append(addi(A0, X0, 0))
        if name != "cm.pop":
            uops.append(jalr(X0, RA))
    regs = "ra" if n == 1 else "ra s0" if n == 2 else f"ra s0-{REG[saved[-1]]}"
    return section, "sequence", "zcmp", uops, f"{name} {{{regs}}} {adjust}"


def zcmp(h):
    """Quadrant 2, bits 15:13 = 101."""
    if bits(h, 12, 8) in (0x18, 0x1A, 0x1C, 0x1E):
        return push_pop(h)
    if bits(h, 12, 10) == 3 and bits(h, 5, 5) == 1:
        r1, r2 = S[bits(h, 9, 7)], S[bits(h, 4, 2)]
        if bits(h, 6, 6) == 1:
            uops = [addi(A0, r1, 0), addi(A1, r2, 0)]
            return "28.13.12", "sequence", "zcmp", uops, f"cm.mva01s {REG[r1]} {REG[r2]}"
        if r1 == r2:
            return reserved("28.13.11")
        uops = [addi(r1, A0, 0), addi(r2, A1, 0)]
        return "28.13.11", "sequence", "zcmp", uops, f"cm.mvsa01 {REG[r1]} {REG[r2]}"
    if bits(h, 12, 10) == 0:
        return reserved("28.10")  # cm.jt and cm.jalt
    return reserved("28.5")  # the rest of c.fsdsp


def quadrant2(h):
    f3 = bits(h, 15, 13)
    rd, rs2, bit12 = bits(h, 11, 7), bits(h, 6, 2), bits(h, 12, 12)
    d, s = REG[rd], REG[rs2]
    if f3 == 0:
        if bit12:
            return custom()
        word = i_type(0x13, 1, rd, rd, rs2)
        if rs2 == 0:
            return hint("27.5.2", f"c.slli64 {d}", word)
        make = hint if rd == X0 else legal
        return make("27.5.2", f"c.slli {d} {rs2:#x}", word)
    if f3 == 2:
        if rd == X0:
            return reserved("27.3.1")
        imm = pick(h, {12: 5, 6: 4, 5: 3, 4: 2, 3: 7, 2: 6})
        return legal("27.3.1", f"c.lwsp {d} {imm}(sp)", lw(rd, SP, imm))
    if f3 == 4:
        if rs2 != 0:
            name, rs1 = ("c.add", rd) if bit12 else ("c.mv", X0)
            make = hint if rd == X0 else legal
            return make("27.5.3", f"{name} {d} {s}", r_type(0, 0, rd, rs1, rs2))
        if rd == X0:
            return legal("27.5.6", "c.ebreak", 0x00100073) if bit12 else reserved("27.4")
        name, link = ("c.jalr", RA) if bit12 else ("c.jr", X0)
        return legal("27.4", f"{name} {d}", jalr(link, rd))
    if f3 == 5:
        return zcmp(h)
    if f3 == 6:
        imm = pick(h, {12: 5, 11: 4, 10: 3, 9: 2, 8: 7, 7: 6})
        return legal("27.3.1", f"c.swsp {s} {imm}(sp)", sw(rs2, SP, imm))
    return reserved("28.5")  # floating-point loads and stores


def decode(h):
    if h & 3 == 3:
        return "27.8", "long", "none", [], ""
    if h == 0:
        return "27.5.4", "illegal", None, [], ""
    return (quadrant0, quadrant1, quadrant2)[h & 3](h)


def dispositions(ext):
    """execute or trap for each CEXT: an extension is on in its own value and in the later ones."""
    first = CEXTS.index(ext) if ext in CEXTS else len(CEXTS)
    return ["execute" if i >= first else "trap" for i in range(len(CEXTS))]


# ---- Table and counts ----


def build():
    rows = []
    for h in range(1 << 16):
        section, cls, ext, words, asm = decode(h)
        rows.append([f"{h:04x}", section, cls, *dispositions(ext), " ".join(f"{w:08x}" for w in words), asm])
    return rows


def hand_counts():
    """The numbers of counts.md: by (quadrant, section, class), by class, and by CEXT."""
    detail, classes, executes = Counter(), {}, {}
    quadrant = None
    with open(COUNTS) as f:
        for line in f:
            if line.startswith("## "):
                found = re.match(r"## Quadrant (\d)", line)
                quadrant = int(found[1]) if found else None
                continue
            cells = [c.strip().strip("`") for c in line.strip().strip("|").split("|")]
            if not line.startswith("|") or not re.fullmatch(r"[\d,]+", cells[-1]):
                continue
            count = int(cells[-1].replace(",", ""))
            if quadrant is not None:
                detail[quadrant, cells[0], cells[1]] += count
            elif cells[0] in CLASSES:
                classes[cells[0]] = count
            elif cells[0] in CEXTS:
                executes[cells[0]] = count
    return detail, classes, executes


def check_counts(rows):
    """Problems where the table and counts.md differ."""
    detail, classes, executes = hand_counts()
    found = Counter((int(r[0], 16) & 3, r[1], r[2]) for r in rows)
    problems = []
    for key in sorted(found.keys() | detail.keys()):
        if found[key] != detail[key]:
            quadrant, section, cls = key
            problems.append(f"quadrant {quadrant}, {section} {cls}: table {found[key]}, counts.md {detail[key]}")
    by_class = Counter(r[2] for r in rows)
    for cls in CLASSES:
        if by_class[cls] != classes.get(cls):
            problems.append(f"{cls}: table {by_class[cls]}, counts.md {classes.get(cls)}")
    for i, cext in enumerate(CEXTS):
        count = sum(r[3 + i] == "execute" and r[2] != "long" for r in rows)
        if count != executes.get(cext):
            problems.append(f"CEXT={cext}: table {count}, counts.md {executes.get(cext)}")
    return problems, by_class


def main():
    if sys.argv[1:] not in ([], ["--check"]):
        sys.exit(__doc__)
    rows = build()
    problems, by_class = check_counts(rows)
    if len({r[0] for r in rows}) != 1 << 16 or len(rows) != 1 << 16:
        problems.append("not one row per halfword")
    if any("," in field for r in rows for field in r):
        problems.append("a field has a comma")
    text = "\n".join([HEADER] + [",".join(r) for r in rows]) + "\n"
    if sys.argv[1:]:
        with open(TABLE, newline="") as f:
            if f.read() != text:
                problems.append("classes.csv is not what this script generates")
    if problems:
        sys.exit("\n".join(f"rvc_table: {p}" for p in problems))
    if not sys.argv[1:]:
        with open(TABLE, "w", newline="") as f:
            f.write(text)
    print(f"rvc_table: OK: {len(rows)} rows, " + ", ".join(f"{c} {by_class[c]}" for c in CLASSES))


if __name__ == "__main__":
    main()
