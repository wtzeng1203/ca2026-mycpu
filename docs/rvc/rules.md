<!-- SPDX-License-Identifier: MIT -->
# Rules for the Compressed Instructions

These rules were written before any RTL of the decoder or the aligner. The decode table, the
ISS and the RTL follow them.

## Sources

Section numbers are those of the ratified manuals of 2025-05-08 (tag `20250508` of
riscv-isa-manual). Later editions number the sections differently.

- "Unpriv": Volume I, Unprivileged Architecture
- "Priv": Volume II, Privileged Architecture

The last column of each table is one of these:

| Source | Meaning |
| --- | --- |
| a section | the manual requires it |
| design choice (project) | the manual leaves it open, and the project specification decides it |
| design choice | neither of them decides it, so it is decided here |
| design choice, provisional | decided here, and final only after the RTL tests of Task 5 pass |

## Classes

Each of the 65,536 halfwords has exactly one class. The first rule that matches decides.

| Order | Class | Rule | Source |
| ---: | --- | --- | --- |
| 1 | `long` | bits 1:0 are 11; the first half of a 32-bit instruction | Unpriv 27.8 |
| 2 | `illegal` | all 16 bits are 0 | Unpriv 27.5.4 |
| 3 | `custom` | `c.slli`, `c.srli` or `c.srai` with shamt[5] = 1, also when rd is `x0` | Unpriv 27.5.2 |
| 4 | `reserved` | a code point that the tables below call `reserved` | see each row |
| 5 | `hint` | a code point that the tables below call `hint`: it computes, but changes no register | Unpriv 27.7 |
| 6 | `sequence` | a valid Zcmp instruction | Unpriv 28.9 |
| 7 | `legal` | any other 16-bit instruction | Unpriv 27.8 |

The class belongs to the encoding and is the same for every `CEXT`. `CEXT` only changes the
disposition:

| Rule | Source |
| --- | --- |
| `reserved`, `custom` and `illegal` always trap | design choice (project) |
| an encoding of an extension that `CEXT` does not enable traps | design choice (project) |
| `long` is not a compressed instruction; the 32-bit decoder judges the whole word | Unpriv 27.8 |
| a `hint` executes as its base instruction, which changes nothing but the pc and counters | Unpriv 27.7 |
| with `CEXT=none` no 16-bit instruction executes | design choice (project) |

## Quadrant 0 (bits 1:0 = 00)

`rd'`, `rs1'` and `rs2'` are `x8` to `x15`.

| Bits 15:13 | Instruction | Expansion or class | Extension | Source |
| --- | --- | --- | --- | --- |
| 000 | `c.addi4spn`, nzuimm not 0 | `addi rd', x2, nzuimm` | Zca | Unpriv 27.5.2 |
| 000 | `c.addi4spn`, nzuimm = 0, rd' not `x8` | `reserved` | | Unpriv 27.5.2 |
| 001 | `c.fld` | `reserved` | | design choice, see F1 |
| 010 | `c.lw` | `lw rd', uimm(rs1')` | Zca | Unpriv 27.3.2 |
| 011 | `c.flw` or `c.ld` | `reserved` | | design choice, see F1 |
| 100 | `c.lbu`, bits 12:10 = 000 | `lbu rd', uimm(rs1')` | Zcb | Unpriv 28.12.1 |
| 100 | `c.lhu`, bits 12:10 = 001, bit 6 = 0 | `lhu rd', uimm(rs1')` | Zcb | Unpriv 28.12.2 |
| 100 | `c.lh`, bits 12:10 = 001, bit 6 = 1 | `lh rd', uimm(rs1')` | Zcb | Unpriv 28.12.3 |
| 100 | `c.sb`, bits 12:10 = 010 | `sb rs2', uimm(rs1')` | Zcb | Unpriv 28.12.4 |
| 100 | `c.sh`, bits 12:10 = 011, bit 6 = 0 | `sh rs2', uimm(rs1')` | Zcb | Unpriv 28.12.5 |
| 100 | bits 12:10 = 011 with bit 6 = 1, or bit 12 = 1 | `reserved` | | Unpriv 27.8 |
| 101 | `c.fsd` | `reserved` | | design choice, see F1 |
| 110 | `c.sw` | `sw rs2', uimm(rs1')` | Zca | Unpriv 27.3.2 |
| 111 | `c.fsw` or `c.sd` | `reserved` | | design choice, see F1 |

## Quadrant 1 (bits 1:0 = 01)

| Bits 15:13 | Instruction | Expansion or class | Extension | Source |
| --- | --- | --- | --- | --- |
| 000 | `c.nop`, imm = 0 | `addi x0, x0, 0` | Zca | Unpriv 27.5.5 |
| 000 | `c.nop`, imm not 0 | `hint`: `addi x0, x0, imm` | Zca | Unpriv 27.5.5 |
| 000 | `c.addi`, rd not `x0`, imm not 0 | `addi rd, rd, imm` | Zca | Unpriv 27.5.2 |
| 000 | `c.addi`, rd not `x0`, imm = 0 | `hint`: `addi rd, rd, 0` | Zca | Unpriv 27.5.2 |
| 001 | `c.jal` | `jal x1, offset` | Zca | Unpriv 27.4 |
| 010 | `c.li`, rd not `x0` | `addi rd, x0, imm` | Zca | Unpriv 27.5.1 |
| 010 | `c.li`, rd = `x0` | `hint`: `addi x0, x0, imm` | Zca | Unpriv 27.5.1 |
| 011 | `c.addi16sp`, rd = `x2`, nzimm not 0 | `addi x2, x2, nzimm` | Zca | Unpriv 27.5.2 |
| 011 | `c.lui`, rd not `x0` or `x2`, imm not 0 | `lui rd, imm` | Zca | Unpriv 27.5.1 |
| 011 | `c.lui`, rd = `x0`, imm not 0 | `hint`: `lui x0, imm` | Zca | Unpriv 27.5.1 |
| 011 | `c.addi16sp`, nzimm = 0 | `reserved` | | Unpriv 27.5.2 |
| 011 | `c.lui`, imm = 0, any other rd | `reserved` | | Unpriv 27.5.1 |
| 100 | `c.srli`, `c.srai`, shamt 1 to 31 | `srli` or `srai rd', rd', shamt` | Zca | Unpriv 27.5.2 |
| 100 | `c.srli`, `c.srai`, shamt = 0 | `hint`: the same with shamt 0 | Zca | Unpriv 27.5.2 |
| 100 | `c.srli`, `c.srai`, shamt[5] = 1 | `custom` | | Unpriv 27.5.2 |
| 100 | `c.andi` | `andi rd', rd', imm` | Zca | Unpriv 27.5.2 |
| 100 | `c.sub`, `c.xor`, `c.or`, `c.and` | `sub`, `xor`, `or` or `and rd', rd', rs2'` | Zca | Unpriv 27.5.3 |
| 100 | `c.subw`, `c.addw` (RV64 only) | `reserved` | | Unpriv 27.8 |
| 100 | `c.mul` | `mul rd', rd', rs2'` | Zcb | Unpriv 28.12.12 |
| 100 | `c.zext.b` | `andi rd', rd', 255` | Zcb | Unpriv 28.12.6 |
| 100 | `c.sext.b` | `sext.b rd', rd'`, always traps | Zcb and Zbb | Unpriv 28.12.7 |
| 100 | `c.zext.h` | `zext.h rd', rd'`, always traps | Zcb and Zbb | Unpriv 28.12.8 |
| 100 | `c.sext.h` | `sext.h rd', rd'`, always traps | Zcb and Zbb | Unpriv 28.12.9 |
| 100 | `c.zext.w` (RV64 only) | `reserved` | | Unpriv 28.8 |
| 100 | `c.not` | `xori rd', rd', -1` | Zcb | Unpriv 28.12.11 |
| 100 | bits 12:10 = 111, bits 6:5 = 11, bits 4:2 = 110 or 111 | `reserved` | | Unpriv 27.8 |
| 101 | `c.j` | `jal x0, offset` | Zca | Unpriv 27.4 |
| 110 | `c.beqz` | `beq rs1', x0, offset` | Zca | Unpriv 27.4 |
| 111 | `c.bnez` | `bne rs1', x0, offset` | Zca | Unpriv 27.4 |

The three instructions that need Zbb are class `legal`, because they are valid instructions of
Zcb. They always trap, because no core here has Zbb (Unpriv 28.8).

## Quadrant 2 (bits 1:0 = 10)

| Bits 15:13 | Instruction | Expansion or class | Extension | Source |
| --- | --- | --- | --- | --- |
| 000 | `c.slli`, rd not `x0`, shamt 1 to 31 | `slli rd, rd, shamt` | Zca | Unpriv 27.5.2 |
| 000 | `c.slli`, shamt = 0, or rd = `x0` with shamt[5] = 0 | `hint`: `slli rd, rd, shamt` | Zca | Unpriv 27.5.2 |
| 000 | `c.slli`, shamt[5] = 1, any rd | `custom` | | Unpriv 27.5.2 |
| 001 | `c.fldsp` | `reserved` | | design choice, see F1 |
| 010 | `c.lwsp`, rd not `x0` | `lw rd, uimm(x2)` | Zca | Unpriv 27.3.1 |
| 010 | `c.lwsp`, rd = `x0` | `reserved` | | Unpriv 27.3.1 |
| 011 | `c.flwsp` or `c.ldsp` | `reserved` | | design choice, see F1 |
| 100 | `c.jr`, rs1 not `x0` | `jalr x0, 0(rs1)` | Zca | Unpriv 27.4 |
| 100 | `c.jr`, rs1 = `x0` | `reserved` | | Unpriv 27.4 |
| 100 | `c.mv`, rd not `x0` | `add rd, x0, rs2` | Zca | Unpriv 27.5.3 |
| 100 | `c.mv`, rd = `x0` | `hint`: `add x0, x0, rs2` | Zca | Unpriv 27.5.3 |
| 100 | `c.ebreak` | `ebreak` | Zca | Unpriv 27.5.6 |
| 100 | `c.jalr`, rs1 not `x0` | `jalr x1, 0(rs1)` | Zca | Unpriv 27.4 |
| 100 | `c.add`, rd not `x0` | `add rd, rd, rs2` | Zca | Unpriv 27.5.3 |
| 100 | `c.add`, rd = `x0` | `hint`: `add x0, x0, rs2` | Zca | Unpriv 27.5.3 |
| 101 | `cm.push`, bits 12:8 = 11000, rlist 4 to 15 | `sequence` | Zcmp | Unpriv 28.13.7 |
| 101 | `cm.pop`, bits 12:8 = 11010, rlist 4 to 15 | `sequence` | Zcmp | Unpriv 28.13.8 |
| 101 | `cm.popretz`, bits 12:8 = 11100, rlist 4 to 15 | `sequence` | Zcmp | Unpriv 28.13.9 |
| 101 | `cm.popret`, bits 12:8 = 11110, rlist 4 to 15 | `sequence` | Zcmp | Unpriv 28.13.10 |
| 101 | the four above with rlist 0 to 3 | `reserved` | | Unpriv 28.13.7 |
| 101 | `cm.mvsa01`, bits 12:10 = 011, bits 6:5 = 01, r1s' not r2s' | `sequence` | Zcmp | Unpriv 28.13.11 |
| 101 | `cm.mvsa01`, r1s' = r2s' | `reserved` | | Unpriv 28.13.11 |
| 101 | `cm.mva01s`, bits 12:10 = 011, bits 6:5 = 11 | `sequence` | Zcmp | Unpriv 28.13.12 |
| 101 | `cm.jt`, `cm.jalt`, bits 12:10 = 000 | `reserved` | | design choice, see F2 |
| 101 | any other value | `reserved` | | design choice, see F1 |
| 110 | `c.swsp` | `sw rs2, uimm(x2)` | Zca | Unpriv 27.3.1 |
| 111 | `c.fswsp` or `c.sdsp` | `reserved` | | design choice, see F1 |

## Code points of extensions that no core here has

The project specification does not name a class for these. All of them trap for every `CEXT`, so
the class does not change what the core does.

| Id | Rule | Source |
| --- | --- | --- |
| F1 | The code points of the compressed floating-point loads and stores are `reserved`. Zca excludes them (Unpriv 28.5). Zclsd uses some of them again (Unpriv 34), and Zcmp and Zcmt use those of `c.fsdsp` | design choice |
| F2 | `cm.jt` and `cm.jalt` are `reserved`. They belong to Zcmt (Unpriv 28.10), and `sequence` is for Zcmp only | design choice |
| F3 | `c.lui` with imm = 0 stays `reserved`, although Zcmop defines eight of these code points (Unpriv 10) | design choice |

They are not `legal`. Every `legal` row is compared with a disassembler for
`rv32imc_zcb_zcmp`, which does not have these extensions, and no value of `CEXT` enables them.
The three Zbb instructions in quadrant 1 are different: they are part of Zcb, and the project
specification says that they keep their class.

## Architectural state (`CEXT` is not `none`)

| Id | Rule | Source |
| --- | --- | --- |
| A1 | `misa` reads `0x40001104`: RV32, I, M and C. Zcb and Zcmp have no bit | Priv 3.1.1 |
| A2 | Writes to `misa` are ignored | Priv 3.1.1 |
| A3 | A write to `mepc` clears bit 0 only | Priv 3.1.14 |
| A4 | An instruction may start at any even address, so cause 0 never occurs | Unpriv 27.1 |
| A5 | `mtvec` keeps its base aligned to 4 bytes | Priv 3.1.7 |
| A6 | The next pc is pc + 2 after a 16-bit instruction and pc + 4 after a 32-bit one | Unpriv 27.1 |
| A7 | `c.jal` and `c.jalr` write pc + 2 to `x1`; `jal` and `jalr` write pc + 4 | Unpriv 27.4 |
| A8 | An illegal 16-bit instruction writes its 16 bits to `mtval`, with zeros above | Priv 3.1.16 |
| A9 | `c.ebreak` traps like `ebreak` | Unpriv 27.5.6 |

## Fetch and alignment

| Id | Rule | Source |
| --- | --- | --- |
| B1 | If the second half of a 32-bit instruction fails to fetch, `mepc` is pc and `mtval` is pc + 2 | Priv 3.1.16 |
| B2 | If the first half fails, `mtval` is pc. The length is not read from a halfword that failed | design choice (project) |
| B3 | The record of a failed fetch has `inst` = 0 | design choice (project) |
| B4 | The aligner keeps at most one leftover halfword, with its pc and its fault bit | design choice (project) |
| B5 | A leftover that is a 16-bit instruction is issued even if the next word failed | design choice |
| B6 | Every redirect empties the leftover and the queue | design choice (project) |
| B7 | `fence.i` empties them too, so a store to a fetched word is visible after it | Unpriv 5 |
| B8 | A 16-bit encoding that must trap expands to `0x00000000`, which the decoder of ID already calls illegal. `inst` and `mtval` use the raw bits | design choice |

## Micro-operations of Zcmp

n is the number of listed registers: rlist - 3 for rlist 4 to 14, and 13 for rlist 15. T is the
value of `sp` above the frame: `sp` before `cm.push`, and `sp + stack_adj` before `cm.pop`.

| Id | Rule | Source |
| --- | --- | --- |
| Z1 | The listed `s` register with the highest number is at T - 4, the next at T - 8, and `ra` at T - 4n | Unpriv 28.13.7 |
| Z2 | stack_adj is 16 (rlist 4 to 7), 32 (8 to 11), 48 (12 to 14) or 64 (15), plus 16 * spimm | Unpriv 28.13.7 |
| Z3 | `cm.push`: `sw` from the highest `s` register down to `s0`, then `ra`, then `addi sp, sp, -stack_adj` | design choice (project) |
| Z4 | `cm.pop`: `lw ra`, then from the highest `s` register down to `s0`, then `addi sp, sp, stack_adj` | design choice (project) |
| Z5 | `cm.popret`: as `cm.pop`, then `jalr x0, 0(ra)` | design choice (project) |
| Z6 | `cm.popretz`: as `cm.pop`, then `addi a0, x0, 0`, then `jalr x0, 0(ra)` | design choice (project) |
| Z7 | `cm.mvsa01`: `addi r1s', a0, 0`, then `addi r2s', a1, 0` | design choice (project) |
| Z8 | `cm.mva01s`: `addi a0, r1s', 0`, then `addi a1, r2s', 0` | design choice (project) |
| Z9 | `sp`, `a0` and the pc change only after every load or store has completed | Unpriv 28.13.4 |
| Z10 | If a micro-operation traps, `mepc` is the pc of the instruction, and the whole instruction runs again after `mret` | Unpriv 28.13.3 |
| Z11 | Stores that completed before the trap stay in memory, and loads that completed stay in their registers | Unpriv 28.13.4 |
| Z12 | `sp` must point to RAM. `cm.*` with `sp` at a device address is not supported | design choice (project) |
| Z13 | Only the last micro-operation counts as a retired instruction | design choice (project) |

## Interrupts around `cm.*`

| Id | Rule | Source |
| --- | --- | --- |
| I1 | No interrupt is taken from the cycle in which micro-operation 1 leaves ID until the last one commits or one of them traps | design choice (project) |
| I2 | During that time older instructions may still be in EX or MEM. The interrupt waits for them too | design choice |
| I3 | `seq_active` is computed in every cycle: EX holds a valid micro-operation, or MEM holds one, or the index is above 0. A single flag fails when two `cm.*` follow each other | design choice, provisional |
| I4 | Micro-operation 1 leaves ID only if no enabled interrupt is pending | design choice, provisional |
| I5 | It also waits while EX holds a store or MEM holds a store to a device, because that store may change an interrupt line | design choice, provisional |
| I6 | `mip` is sampled once, when micro-operation 1 leaves ID. Every record uses this sample while `seq_active` is 1 | design choice, provisional |
| I7 | An exception of a micro-operation goes before a pending interrupt | design choice |
| I8 | The ISS checks for interrupts only before micro-operation 1 | design choice |

## Retire log, version 3

| Id | Rule | Source |
| --- | --- | --- |
| L1 | Each micro-operation has its own line with `uop=<k>/<n>`, where n is the number of micro-operations. Every cycle appears once in the log | design choice (project) |
| L2 | k counts from 1, and k = n is the last one | design choice |
| L3 | The hardware fields are index (0 to 15, 4 bits), count (1 to 16, 5 bits) and last (1 bit). All of them are 0 in any other record. The harness prints k = index + 1 | design choice |
| L4 | `next` of a micro-operation that is not the last one is its own pc | design choice (project) |
| L5 | `inst` of a 16-bit instruction is its 16 bits, with zeros above | design choice (project) |
| L6 | In the cycle in which a micro-operation traps, the log has one trap line and no commit line | design choice |
| L7 | That trap line has no `uop` field | design choice |
| L8 | A log of version 2, without `uop`, can still be read | design choice (project) |
