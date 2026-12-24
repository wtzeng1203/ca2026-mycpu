# T3.Q2 - Tick Divisor Measurement

The prediction is in `notes/t3-q2.md` (commit 6beccab), pushed before this run.

## 1. Run Information

| Item | Value |
| --- | --- |
| TICK_DIVISOR | 34 |
| Program build | rv32im_zicsr |
| Model | `build/t3-tick34` |
| Run stamp | `head=6beccabb08f2`, `pred=T3.Q2@6beccabb08` |

Commands, run in `3-csr-trap/`:

```shell
make verilator TICK_DIVISOR=34
make sim TICK_DIVISOR=34 \
  ELF=../build/sw/mycpu/rv32im_zicsr/irqtrap.elf \
  SIM_ARGS="+retire-log=$HOME/hw3-logs/t3-q2-tick34.retire.log"
make sim ELF=../build/sw/mycpu/rv32im_zicsr/perf.elf
make sim TICK_DIVISOR=34 ELF=../build/sw/mycpu/rv32im_zicsr/perf.elf
make cosim-programs TICK_DIVISOR=34
```

Output of irqtrap:

```
checksum: 88080046
ticks: 6
wfi: 2 more ticks, woken at least twice
mie: 00000000, mip.MTIP: 1, bad causes: 0
perf: 0 of 8 ticks landed in the checksum
cycles=412193 instret=309236
```

## 2. Prediction and Measurement

| Item | Predicted | Measured | Difference |
| --- | ---: | ---: | ---: |
| Total cycles | 412227 | 412193 | -34 |
| instret | 309264 | 309236 | -28 |
| Stage A - Checksum | 28142 | 28142 | 0 |
| Stage B - Busy waiting | 278513 | 278485 | -28 |
| Stage C - WFI | 102118 | 102112 | -6 |
| Stage D - Final check | 3454 | 3454 | 0 |

The difference is one timer tick, inside the predicted range of +/- 272 cycles.

## 3. Timeline

| Event | Predicted | Measured | Difference |
| --- | ---: | ---: | ---: |
| First mtimecmp | 1501 | 1501 | 0 |
| First interrupt | 51035 | 51035 | 0 |
| Interrupt interval | 51034 | 51034 | 0 |
| Sixth interrupt | 306205 | 306205 | 0 |
| Sixth handler ends | 306261 | 306261 | 0 |
| Stage B ends | 306655 | 306627 | -28 |
| Read mtime before the first WFI | 306692 | 306664 (derived) | -28 |
| mtime value read | 9020 | 9019 (derived) | -1 tick |
| mtimecmp for the first WFI | 10520 | 10519 | -1 tick |
| First WFI wakes up | 357681 | 357647 | -34 |
| First WFI waiting time | 50974 | 50968 | -6 |
| Seventh interrupt | 357683 | 357649 | -34 |
| Second WFI wakes up | 408715 | 408681 | -34 |
| Second WFI waiting time | 50961 | 50961 | 0 |
| Eighth handler ends | 408773 | 408739 | -34 |
| Program ends | 412227 | 412193 | -34 |

Derived values:

- Read mtime: 306627 + 37 = 306664
- mtime value: 10519 - 1500 = 9019

## 4. Why Are Total Cycles 34 Lower?

Stage B ends 28 cycles earlier, so the timer is read at cycle 306664 instead of
306692.

This crosses the tick boundary at cycle 306681. The mtime value changes from
9020 to 9019, so mtimecmp is also one tick smaller.

The first WFI therefore wakes up 34 cycles earlier.

- Stage B: -28 cycles
- Stage C: -6 cycles
- Total: -34 cycles

Without crossing the tick boundary, mtime would remain the same and WFI would not
wake up earlier.

## 5. Why Is Stage B 28 Cycles Shorter?

Some work after the first output line is already completed before the first
interrupt. The default and measured logs both show a gap of 31 cycles.

```
default line 1: 28547 reach while loop: 28578 gap: 31
tick34 line 1: 28142 reach while loop: 28173 gap: 31
```

| Cause | Cycles |
| --- | ---: |
| Work already completed | -31 |
| First cycle after mret | +1 |
| Extra loop pass with the old ticks value | +2 |
| Total | -28 |

The retire log at cycles 306262 to 306264 shows the three additional cycles.

```
306261 pc=800000d0 inst=30200073 rd=0 val=00000000 mem=-
306262 pc=80000268 inst=fef77ee3 rd=0 val=00000000 mem=-
306263 pc=80000264 inst=8141a783 rd=15 val=00000006 mem=r:800020a4:4:00000006
306264 pc=80000268 inst=fef77ee3 rd=0 val=00000000 mem=-
306265 pc=8000026c inst=8141a583 rd=11 val=00000006 mem=r:800020a4:4:00000006
```

## 6. Why Does n = 34 Add 376665 Cycles?

The same timer period of 1500 ticks now takes 51000 CPU cycles instead of 1500.

| Stage | n = 1 | n = 34 | Change | Reason |
| --- | ---: | ---: | ---: | --- |
| A | 28547 | 28142 | -405 | No interrupts during checksum |
| B | 394 | 278485 | +278091 | Longer busy waiting |
| C | 3133 | 102112 | +98979 | Longer WFI waiting |
| D | 3454 | 3454 | 0 | Unchanged |
| Total | 35528 | 412193 | +376665 | |

-405 + 278091 + 98979 = 376665 cycles

The change of stage C is the change of the two WFI waits:

(50968 - 1485) + (50961 - 1465) = 98979 cycles

## 7. Cycles Without a Retired Instruction

| Source | n = 1 | n = 34 |
| --- | ---: | ---: |
| 30 divisions, 34 cycles each | 1020 | 1020 |
| First WFI wait | 1485 | 50968 |
| Second WFI wait | 1465 | 50961 |
| 8 traps | 8 | 8 |
| cycles - instret | 3978 | 102957 |

## 8. Program Output and CoSim

| Output | Result |
| --- | --- |
| irqtrap: checksum, ticks, wfi, mie lines | Unchanged |
| irqtrap: perf line | 6 of 8 changes to 0 of 8 |
| irqtrap: cycles and instret | 35528 / 31550 changes to 412193 / 309236 |
| perf: every line | Unchanged, cycles=17028 instret=12846 |
| cosim-programs | All 16 programs passed |

- perf: Uses CPU performance counters, not the CLINT timer. The timer divisor does
  not affect its execution.
- CoSim: Uses the same timer divisor and reads mip to make independent interrupt
  decisions. All 16 programs passed, showing that the core and reference model
  agree for these tests.

```
PASS irqtrap: 309244 records in 412193 cycles (102949 without a record) agree with the golden model, exit 0
```

- 309244 records = 309236 retired instructions + 8 traps
- 102949 cycles without a record = 1020 + 50968 + 50961
