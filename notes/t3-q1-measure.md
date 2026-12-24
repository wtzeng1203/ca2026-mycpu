# T3.Q1 - Interrupted Division Measurement

The prediction is in `notes/t3-q1.md` (commit 19b1056), pushed before the first
run. The program is `software/programs/myirq` (commit d15ce7c).

## 1. Run Information

- PERIOD = 1320, divisor = 7
- Run stamp: `head=19b1056f1c3e`

Commands, run in `3-csr-trap/`:

```shell
make -C ../software myirq ARCH=rv32im_zicsr
make sim ELF=../build/sw/mycpu/rv32im_zicsr/myirq.elf \
  SIM_ARGS="+retire-log=$HOME/hw3-logs/t3-q1.retire.log"
```

Program output:

```
perf: checksum ee09d505
ticks: 6
wfi: 2 more ticks, woken at least twice
mie: 00000000, mip.MTIP: 1, bad causes: 0
perf: 6 of 8 ticks landed in the checksum
cycles=143431 instret=37636
```

## 2. Prediction and Measurement

| Item | Predicted | Measured | Difference |
| --- | ---: | ---: | ---: |
| First interrupt | 1376 | 1376 | 0 |
| Second interrupt | 2735 | 2735 | 0 |
| Third interrupt | 4094 | 4094 | 0 |
| Fourth interrupt | 5453 | 5453 | 0 |
| Fifth interrupt | 6812 | 6812 | 0 |
| Sixth interrupt | 8171 | 8171 | 0 |
| Discarded by the first interrupt | 27 | 27 | 0 |
| Discarded by interrupts 2 to 6, each | 30 | 30 | 0 |
| Division waiting after mret | 34 | 34 | 0 |
| First WFI wait | 1305 | 1305 | 0 |
| Second WFI wait | 1285 | 1285 | 0 |
| cycles - instret | 105795 | 105795 | 0 |

## 3. Three Interrupts

The retire log counts cycles from 1 and mtime starts at 0, so mtime reaches the
value t in cycle t + 1.

| Interrupt | mtimecmp | mtime reaches it | Interrupt record | Instruction it preceded |
| --- | ---: | ---: | ---: | --- |
| 1 | 1375 | Cycle 1376 | Cycle 1376 | `divu a3,a5,a6` at 80000248 |
| 2 | 2734 | Cycle 2735 | Cycle 2735 | `divu a3,a5,a6` at 80000248 |
| 7 | 138561 | Cycle 138562 | Cycle 138564 | `csrc mstatus,a3` at 800002ec |

The mtimecmp of interrupt 7 is derived from the cycle in which wfi retires.

Interrupts 1 and 2 are taken in the cycle in which the timer becomes pending,
because interrupts are enabled during the checksum.

Interrupt 7 is taken two cycles later. The program waits in wfi with MIE = 0, so
wfi wakes up but the interrupt is not taken. The next instruction, csrs mstatus,
sets MIE, and the interrupt is taken before the instruction after it.

Record of interrupt 1:

```
pc=80000244 inst=00a787b3 next=80000248 rd=15 val=961d9892 mem=- csr=- trap=- halt=0 mip=-
idle 27
pc=80000248 inst=00000000 next=80000044 rd=0 val=00000000 mem=- csr=- trap=80000007:00000000 halt=0 mip=00000080
pc=80000044 inst=fc010113 next=80000048 rd=2 val=803fffb0 mem=- csr=- trap=- halt=0 mip=00000080
```

Record of interrupt 7:

```
pc=800002e4 inst=10500073 next=800002e8 rd=0 val=00000000 mem=- csr=- trap=- halt=0 mip=-
pc=800002e8 inst=3006a073 next=800002ec rd=0 val=00000000 mem=- csr=300:00001888 trap=- halt=0 mip=00000080
pc=800002ec inst=00000000 next=80000044 rd=0 val=00000000 mem=- csr=- trap=80000007:00000000 halt=0 mip=00000080
pc=80000044 inst=fc010113 next=80000048 rd=2 val=803fffb0 mem=- csr=- trap=- halt=0 mip=00000080
```

## 4. A Division in Progress

Interrupt 1 lands on divu after 27 cycles of waiting.

| Cycles | What happens |
| --- | --- |
| 1349 to 1375 | divu waits for 27 cycles |
| 1376 | The interrupt is taken, divu does not retire |
| 1377 to 1444 | The handler runs, mret retires in cycle 1444 |
| 1445 to 1478 | divu waits again for 34 cycles |
| 1479 | divu retires |

- Lost cycles of the division: 27
- Cycles of the division after mret: 34 + 1 = 35

The unfinished division is discarded when the interrupt occurs. mepc points to
divu, so the CPU restarts the division from the beginning after mret. The
previous waiting cycles are not reused.

The offset in the loop is the same for interrupts 2 to 6, because each division
restarts at the same point and the interval is always 1320 + 39 = 1359 cycles.
Each of them discards 30 cycles.

## 5. Cycles Minus Instret

143431 - 37636 = 105795

Counted from the retire log:

| Event | Count | Cycles |
| --- | ---: | ---: |
| Completed divisions in the checksum loop | 3000 | 102000 |
| Completed divisions in printf | 30 | 1020 |
| Discarded waiting of interrupted divisions | 6 | 177 |
| WFI waits | 2 | 2590 |
| Trap cycles | 8 | 8 |
| Total | | 105795 |

- Completed divisions: 3030 * 34 = 103020
- Discarded waiting: 27 + 5 * 30 = 177
- WFI waits: 1305 + 1285 = 2590

The six interrupted divisions still count as completed divisions once, because
they retire after they are repeated. Only their first attempts are extra.
