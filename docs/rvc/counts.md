<!-- SPDX-License-Identifier: MIT -->
# Class Counts, Derived from the Encoding Fields

These counts come from the widths of the encoding fields in the manual, not from the script.
`scripts/density/rvc_table.py` compares them with the table it generates, for each section and
class, and fails on any difference. The sections are those of [rules.md](rules.md).

A quadrant has 2^14 = 16,384 halfwords, and one value of bits 15:13 has 2^11 = 2,048.

## Quadrant 0

| Section | Class | Instruction | Derivation | Count |
| --- | --- | --- | --- | ---: |
| 27.5.4 | `illegal` | all zero | 1 | 1 |
| 27.5.2 | `legal` | `c.addi4spn` | (2^8 - 1) immediates * 8 rd' | 2,040 |
| 27.5.2 | `reserved` | `c.addi4spn`, nzuimm = 0 | 8 rd' - 1 that is all zero | 7 |
| 27.3.2 | `legal` | `c.lw`, `c.sw` | 2 * 2,048 | 4,096 |
| 28.5 | `reserved` | `c.fld`, `c.flw`, `c.fsd`, `c.fsw` | 4 * 2,048 | 8,192 |
| 28.12.1 | `legal` | `c.lbu` | 8 rs1' * 4 offsets * 8 rd' | 256 |
| 28.12.2 | `legal` | `c.lhu` | 8 rs1' * 2 offsets * 8 rd' | 128 |
| 28.12.3 | `legal` | `c.lh` | 8 rs1' * 2 offsets * 8 rd' | 128 |
| 28.12.4 | `legal` | `c.sb` | 8 rs1' * 4 offsets * 8 rs2' | 256 |
| 28.12.5 | `legal` | `c.sh` | 8 rs1' * 2 offsets * 8 rs2' | 128 |
| 27.8 | `reserved` | next to `c.sh` | bit 6 = 1: 8 * 2 * 8 | 128 |
| 27.8 | `reserved` | bits 15:12 = 1001 | 2^10 | 1,024 |

## Quadrant 1

| Section | Class | Instruction | Derivation | Count |
| --- | --- | --- | --- | ---: |
| 27.5.5 | `legal` | `c.nop` | 1 | 1 |
| 27.5.5 | `hint` | `c.nop`, imm not 0 | 2^6 - 1 | 63 |
| 27.5.2 | `legal` | `c.addi` | 31 rd * 63 immediates | 1,953 |
| 27.5.2 | `hint` | `c.addi`, imm = 0 | 31 rd | 31 |
| 27.4 | `legal` | `c.jal`, `c.j`, `c.beqz`, `c.bnez` | 4 * 2,048 | 8,192 |
| 27.5.1 | `legal` | `c.li` | 31 rd * 64 immediates | 1,984 |
| 27.5.1 | `hint` | `c.li`, rd = `x0` | 64 immediates | 64 |
| 27.5.2 | `legal` | `c.addi16sp` | 2^6 - 1 | 63 |
| 27.5.2 | `reserved` | `c.addi16sp`, nzimm = 0 | 1 | 1 |
| 27.5.1 | `legal` | `c.lui` | 30 rd * 63 immediates | 1,890 |
| 27.5.1 | `hint` | `c.lui`, rd = `x0` | 63 immediates | 63 |
| 27.5.1 | `reserved` | `c.lui`, imm = 0 | 32 rd - `x2` | 31 |
| 27.5.2 | `legal` | `c.srli`, `c.srai` | 2 * 8 rd' * 31 shift amounts | 496 |
| 27.5.2 | `hint` | `c.srli`, `c.srai`, shamt = 0 | 2 * 8 rd' | 16 |
| 27.5.2 | `custom` | `c.srli`, `c.srai`, shamt[5] = 1 | 2 * 8 rd' * 32 shift amounts | 512 |
| 27.5.2 | `legal` | `c.andi` | 8 rd' * 64 immediates | 512 |
| 27.5.3 | `legal` | `c.sub`, `c.xor`, `c.or`, `c.and` | 4 * 8 rd' * 8 rs2' | 256 |
| 27.8 | `reserved` | `c.subw`, `c.addw` | 2 * 8 rd' * 8 rs2' | 128 |
| 28.12.12 | `legal` | `c.mul` | 8 rd' * 8 rs2' | 64 |
| 28.12.6 | `legal` | `c.zext.b` | 8 rd' | 8 |
| 28.12.7 | `legal` | `c.sext.b` | 8 rd' | 8 |
| 28.12.8 | `legal` | `c.zext.h` | 8 rd' | 8 |
| 28.12.9 | `legal` | `c.sext.h` | 8 rd' | 8 |
| 28.8 | `reserved` | `c.zext.w` | 8 rd' | 8 |
| 28.12.11 | `legal` | `c.not` | 8 rd' | 8 |
| 27.8 | `reserved` | bits 4:2 = 110 or 111, next to `c.not` | 2 * 8 rd' | 16 |

## Quadrant 2

| Section | Class | Instruction | Derivation | Count |
| --- | --- | --- | --- | ---: |
| 27.5.2 | `legal` | `c.slli` | 31 rd * 31 shift amounts | 961 |
| 27.5.2 | `hint` | `c.slli`, shamt = 0 | 32 rd | 32 |
| 27.5.2 | `hint` | `c.slli`, rd = `x0`, shamt not 0 | 31 shift amounts | 31 |
| 27.5.2 | `custom` | `c.slli`, shamt[5] = 1 | 32 rd * 32 shift amounts | 1,024 |
| 27.3.1 | `legal` | `c.lwsp` | 31 rd * 64 offsets | 1,984 |
| 27.3.1 | `reserved` | `c.lwsp`, rd = `x0` | 64 offsets | 64 |
| 27.3.1 | `legal` | `c.swsp` | 2,048 | 2,048 |
| 28.5 | `reserved` | `c.fldsp`, `c.flwsp`, `c.fswsp` | 3 * 2,048 | 6,144 |
| 27.4 | `legal` | `c.jr`, `c.jalr` | 2 * 31 rs1 | 62 |
| 27.4 | `reserved` | `c.jr`, rs1 = `x0` | 1 | 1 |
| 27.5.6 | `legal` | `c.ebreak` | 1 | 1 |
| 27.5.3 | `legal` | `c.mv`, `c.add` | 2 * 31 rd * 31 rs2 | 1,922 |
| 27.5.3 | `hint` | `c.mv`, `c.add`, rd = `x0` | 2 * 31 rs2 | 62 |
| 28.13.7 | `sequence` | `cm.push` | 12 rlist * 4 spimm | 48 |
| 28.13.8 | `sequence` | `cm.pop` | 12 rlist * 4 spimm | 48 |
| 28.13.9 | `sequence` | `cm.popretz` | 12 rlist * 4 spimm | 48 |
| 28.13.10 | `sequence` | `cm.popret` | 12 rlist * 4 spimm | 48 |
| 28.13.7 | `reserved` | the four above, rlist 0 to 3 | 4 * 4 rlist * 4 spimm | 64 |
| 28.13.11 | `sequence` | `cm.mvsa01` | 8 r1s' * 7 other r2s' | 56 |
| 28.13.11 | `reserved` | `cm.mvsa01`, r1s' = r2s' | 8 | 8 |
| 28.13.12 | `sequence` | `cm.mva01s` | 8 r1s' * 8 r2s' | 64 |
| 28.10 | `reserved` | `cm.jt`, `cm.jalt` | 2^8 indexes | 256 |
| 28.5 | `reserved` | bits 12:10 = 001 or 010 | 2 * 2^8 | 512 |
| 28.5 | `reserved` | bits 12:10 = 011, bits 6:5 = 00 or 10 | 2 * 8 * 8 | 128 |
| 28.5 | `reserved` | bits 12:11 = 10 | 2^9 | 512 |
| 28.5 | `reserved` | bits 12:11 = 11, bit 8 = 1 | 4 * 2^6 | 256 |

## Quadrant 3

| Section | Class | Instruction | Derivation | Count |
| --- | --- | --- | --- | ---: |
| 27.8 | `long` | the first half of a 32-bit instruction | 2^14 | 16,384 |

## Totals

| Class | Quadrant 0 | Quadrant 1 | Quadrant 2 | Quadrant 3 | Count |
| --- | ---: | ---: | ---: | ---: | ---: |
| `long` | 0 | 0 | 0 | 16,384 | 16,384 |
| `legal` | 7,032 | 15,451 | 6,978 | 0 | 29,461 |
| `sequence` | 0 | 0 | 312 | 0 | 312 |
| `hint` | 0 | 237 | 125 | 0 | 362 |
| `reserved` | 9,351 | 184 | 7,945 | 0 | 17,480 |
| `custom` | 0 | 512 | 1,024 | 0 | 1,536 |
| `illegal` | 1 | 0 | 0 | 0 | 1 |
| all | 16,384 | 16,384 | 16,384 | 16,384 | 65,536 |

The `hint` total equals the sum of the RV32 rows of the HINT table in Unpriv 27.7:
63 + 31 + 64 + 63 + 31 + 27 + 4 + 31 + 1 + 31 + 8 + 8 = 362.

## Halfwords that execute

Without `long`, for each value of `CEXT`:

| `CEXT` | Derivation | Count |
| --- | --- | ---: |
| `none` | no 16-bit instruction | 0 |
| `c` | 29,461 `legal` - 976 of Zcb - 24 that need Zbb + 362 `hint` | 28,823 |
| `zcb` | 28,823 + 976 | 29,799 |
| `zcmp` | 29,799 + 312 `sequence` | 30,111 |

Zcb has 256 + 128 + 128 + 256 + 128 = 896 loads and stores, and 64 + 8 + 8 = 80 for `c.mul`,
`c.zext.b` and `c.not`. The 24 are `c.sext.b`, `c.zext.h` and `c.sext.h`.
