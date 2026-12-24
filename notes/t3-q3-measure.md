# T3.Q3 - Performance Counter Measurement

The prediction is in `notes/t3-q3.md` (commit 56c234a), pushed before the first
run. The program is `software/programs/myperf` (commit e9bc113).

## 1. Commands

Run in `3-csr-trap/`:

```shell
make -C ../software myperf ARCH=rv32im_zicsr
make sim ELF=../build/sw/mycpu/rv32im_zicsr/myperf.elf \
  SIM_ARGS="+retire-log=$HOME/hw3-logs/t3-q3.retire.log"
```

Run stamp: `head=56c234a30ac9`

## 2. Program Output

```
perf: digit sum 21
perf: mcycle 595
perf: minstret 51
perf: event 1 (divider busy) 544
perf: event 2 (taken branch or jump) 9
perf: event 3 (trap taken) 0
perf: event 4 (load-use stall) 0
perf: event 5 (flush bubble) 0
perf: event 6 (I-side wait) 0
perf: event 7 (D-side wait) 0
perf: event 8 (other) 0
partition: mcycle - minstret equals the sum of events 1, 4, 5, 6, 7, 8
traps in the loop: 0
cycles=12284 instret=10516
```

The last line covers the whole program, not the measured region.

## 3. Prediction and Measurement

| Item | Predicted | Measured | Difference |
| --- | ---: | ---: | ---: |
| Digit sum | 21 | 21 | 0 |
| mcycle | 595 | 595 | 0 |
| minstret | 51 | 51 | 0 |
| Event 1 | 544 | 544 | 0 |
| Event 2 | 9 | 9 | 0 |
| Events 3 to 8 | 0 | 0 | 0 |

Event 2 is 9: one jal, seven taken bgeu and one ret. The last bgeu is not taken,
because the old n is 3, which is smaller than 10.

## 4. Partition Identity

- mcycle - minstret = 595 - 51 = 544
- Events 1 + 4 + 5 + 6 + 7 + 8 = 544 + 0 + 0 + 0 + 0 + 0 = 544

The identity holds. All cycles without a retired instruction come from the 16
divisions: 16 * 34 = 544.

## 5. Moving the Final csrw One Instruction Later

Temporary change in `main.c`, restored after the run:

```diff
-    CSRW(mcountinhibit, INHIBIT_ALL);
     c[0] = CSRR(mcycle);
+    CSRW(mcountinhibit, INHIBIT_ALL);
     c[1] = CSRR(minstret);
```

Commands:

```shell
make -C ../software myperf ARCH=rv32im_zicsr BUILD=../build/t3-q3
make sim ELF=../build/t3-q3/sw/mycpu/rv32im_zicsr/myperf.elf \
  SIM_ARGS="+retire-log=$HOME/hw3-logs/t3-q3-late.retire.log"
```

Run stamp: `head=56c234a30ac9+`. The `+` is the temporary change.

End of the measured region:

```
80000130: 00050593  mv    a1,a0
80000134: b00029f3  csrr  s3,mcycle
80000138: 32049073  csrw  mcountinhibit,s1
8000013c: b02027f3  csrr  a5,minstret
```

| Item | Before | Predicted after | Measured after |
| --- | ---: | ---: | ---: |
| mcycle value read | 595 | 594 | 594 |
| minstret value read | 51 | 52 | 52 |
| Difference of read values | 544 | 542 | 542 |
| Event 1 | 544 | 544 | 544 |
| Event 2 | 9 | 9 | 9 |
| Partition line | equals | differs from | differs from |
| Exit code | 0 | 1 | 1 |

The instruction that enters the measured region is `csrr s3,mcycle`.

| Counter | What it does with that instruction |
| --- | --- |
| mcycle | Counts its cycle: +1 in the counter |
| minstret | Counts it when it retires: +1 |
| Event 1 | Unchanged, no division |
| Event 2 | Unchanged, no jump or taken branch |
| Events 3 to 8 | Unchanged, no trap and no wait |

A counter is updated at the end of the cycle, so csrr reads the value before the
update. The value it reads includes neither its own cycle nor the cycle of the
following csrw. This is why the program sees 594, although the counter itself
stops at 596 (derived: 594 + csrr + csrw).

minstret is read after the freeze, so its value includes both instructions.

The program therefore computes 594 - 52 = 542, two less than the 544 stall
cycles. The counters are not wrong. The two values were read at different times.

This shows why the counters must be frozen before the first one is read.
