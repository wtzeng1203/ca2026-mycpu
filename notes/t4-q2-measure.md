# T4.Q2 - Two Producers Measurement

The prediction is in `notes/t4-q2.md` (commit f8cbe77), pushed before the first
run. The program is `software/programs/myhazard` (commit a39e60c).

## 1. Commands

Run in `4-pipeline/`, once for each variant (`Stall`, `Forward`,
`EarlyBranch`):

```shell
make sim VARIANT=Stall ELF=../build/sw/mycpu/rv32im_zicsr/myhazard.elf \
  SIM_ARGS="+retire-log=$HOME/hw3-logs/t4-q2-Stall.retire.log"
```

Waveform of the Stall variant:

```shell
make sim VARIANT=Stall ELF=../build/sw/mycpu/rv32im_zicsr/myhazard.elf \
  SIM_ARGS="+trace=../build/t4-q2-stall.fst"
```

Run stamp: `head=f8cbe77c8e83`

## 2. Whole Program

| Variant | cycles | instret |
| --- | ---: | ---: |
| Stall | 2061 | 1469 |
| Forward | 1795 | 1469 |
| EarlyBranch | 1660 | 1469 |

The instruction count is the same on every variant. These numbers include the
code outside the loop.

## 3. Loop: Prediction and Measurement

The loop is counted from the first instruction at 80000058 to the last bnez at
80000088. An `idle N` line in the retire log means N cycles in which no
instruction retires.

| Item | Variant | Predicted | Measured | Difference |
| --- | --- | ---: | ---: | ---: |
| Idle before C (80000070) | Stall | 2 | 2 | 0 |
| Idle before C (80000070) | Forward | 0 | 0 | 0 |
| Idle before C (80000070) | EarlyBranch | 0 | 0 | 0 |
| Idle before the branch target (80000058) | Stall | 2 | 2 | 0 |
| Idle before the branch target (80000058) | Forward | 2 | 2 | 0 |
| Idle before the branch target (80000058) | EarlyBranch | 1 | 1 | 0 |
| Loop cycles | Stall | 1698 | 1698 | 0 |
| Loop cycles | Forward | 1498 | 1498 | 0 |
| Loop cycles | EarlyBranch | 1399 | 1399 | 0 |

- The idle count before C is the same in all 100 iterations.
- The idle count before the branch target is the same for all 99 taken branches.
- There is no other idle cycle in the loop, so no other hazard adds a stall.

## 4. Where the Cycles Go

| Variant | Instructions | Stall | Flush | Total |
| --- | ---: | ---: | ---: | ---: |
| Stall | 1300 | 200 | 198 | 1698 |
| Forward | 1300 | 0 | 198 | 1498 |
| EarlyBranch | 1300 | 0 | 99 | 1399 |

- Stall to Forward saves 200 cycles: forwarding removes both stall cycles of C.
- Forward to EarlyBranch saves 99 cycles: each taken branch makes one flush
  bubble instead of two. The stall count does not change, because C is not a
  branch.

## 5. The Stall Cycles in One Iteration

Second iteration on the Stall variant. In the retire log, C retires in cycle 80
(counted from 1) after `idle 2`, so P2 retires in cycle 77 and P1 in cycle 76.
An instruction retires in MEM, which gives the other stages:

| Cycle | ID | EX | MEM | WB | Retires |
| --- | --- | --- | --- | --- | --- |
| 76 | C (wait) | P2 | P1 | - | P1 |
| 77 | C (wait) | bubble | P2 | P1 | P2 |
| 78 | C (leave) | bubble | bubble | P2 | idle |
| 79 | addi | C | bubble | bubble | idle |
| 80 | nop | addi | C | bubble | C |

C waits in ID in cycles 76 and 77. The two bubbles made in these cycles reach
MEM in cycles 78 and 79, and they are the `idle 2` before C.

The value of a1 can already be read in cycle 77, but a2 only in cycle 78. C waits
for the later one, so the two dependencies cost 2 cycles and not 2 + 1 = 3.

## 6. The Same Cycles in the Waveform

`build/t4-q2-stall.fst`, signals of the hazard unit and the register file. The
waveform counts cycles from 0, so its cycle 75 is cycle 76 of section 5.

| Signal | 75 | 76 | 77 | 78 | 79 |
| --- | ---: | ---: | ---: | ---: | ---: |
| hazard io_stall | 1 | 1 | 0 | 0 | 0 |
| hazard io_id_rs1 | 11 | 11 | 11 | 5 | 0 |
| hazard io_id_rs2 | 12 | 12 | 12 | 31 | 0 |
| hazard io_ex_valid | 1 | 0 | 0 | 1 | 1 |
| hazard io_ex_rd | 12 | 8 | 8 | 8 | 5 |
| hazard io_mem_valid | 1 | 1 | 0 | 0 | 1 |
| hazard io_mem_rd | 11 | 12 | 8 | 8 | 8 |
| regs io_wen | 0 | 1 | 1 | 0 | 0 |
| regs io_rd | 0 | 11 | 12 | 8 | 8 |

Register 11 is a1, 12 is a2, 8 is s0 and 5 is t0. An rd next to a valid or wen
of 0 has no meaning.

- Cycle 75: C reads 11 and 12, P2 is in EX and P1 is in MEM. io_stall is 1.
- Cycle 76: P1 writes a1 in WB, but P2 is still in MEM. io_stall is 1.
- Cycle 77: P2 writes a2 in WB, and C reads it in the same cycle. io_stall is 0
  and C leaves ID.
- Cycle 78: C is in EX (rd = 8), and the next instruction, addi, is in ID.

io_stall is 1 for exactly two cycles, as predicted.
