# T4.Q3 - CSR Read Cost Measurement

The prediction is in `notes/t4-q3.md` (commit 07f54ea), pushed before the first
run. The program is `software/programs/mycsr` (commit 00a29ee).

## 1. Commands

Run in `4-pipeline/`, once for each variant (`Stall`, `Forward`,
`EarlyBranch`):

```shell
make sim VARIANT=Stall ELF=../build/sw/mycpu/rv32im_zicsr/mycsr.elf \
  SIM_ARGS="+retire-log=$HOME/hw3-logs/t4-q3-Stall.retire.log"
```

## 2. Program Output

Stall variant:

```
perf: twice the last value read 396
perf: mcycle 1804
perf: minstret 1202
perf: event 1 (divider busy) 0
perf: event 2 (taken branch or jump) 99
perf: event 3 (trap taken) 0
perf: event 4 (load-use stall) 0
perf: event 5 (flush bubble) 198
perf: event 6 (I-side wait) 0
perf: event 7 (D-side wait) 0
perf: event 8 (other) 404
partition: mcycle - minstret equals the sum of events 1, 4, 5, 6, 7, 8
traps in the loop: 0
```

Forward prints the same values. EarlyBranch prints `mcycle` 1705, event 5 = 99
and 198 for twice the last value read. Its other lines are the same.

## 3. Prediction and Measurement

| Item | Variant | Predicted | Measured | Difference |
| --- | --- | ---: | ---: | ---: |
| minstret | all | 1202 | 1202 | 0 |
| Event 4 | all | 0 | 0 | 0 |
| Event 5 | Stall, Forward | 198 | 198 | 0 |
| Event 5 | EarlyBranch | 99 | 99 | 0 |
| Event 8 | all | 404 | 404 | 0 |
| mcycle | Stall, Forward | 1804 | 1804 | 0 |
| mcycle | EarlyBranch | 1705 | 1705 | 0 |
| CPI | Stall, Forward | 1.501 | 1.501 | 0 |
| CPI | EarlyBranch | 1.418 | 1.418 | 0 |
| Last counter value x 2 | Stall, Forward | 396 | 396 | 0 |
| Last counter value x 2 | EarlyBranch | 198 | 198 | 0 |

Partition check:

- Stall, Forward: 1804 - 1202 = 602 = 0 + 198 + 404
- EarlyBranch: 1705 - 1202 = 503 = 0 + 99 + 404

## 4. Where the Idle Cycles Are

Idle cycles in the measured region, counted from the retire logs:

| Before | Instruction | Stall | Forward | EarlyBranch | Event |
| --- | --- | ---: | ---: | ---: | --- |
| 800000f4 | li, after the starting csrw | 2 x 1 | 2 x 1 | 2 x 1 | 8 |
| 80000108 | csrr | 2 x 100 | 2 x 100 | 2 x 100 | 8 |
| 8000010c | add, reads the result | 2 x 100 | 2 x 100 | 2 x 100 | 8 |
| 80000128 | the final csrw | 2 x 1 | 2 x 1 | 2 x 1 | 8 |
| 800000f8 | nop, the branch target | 2 x 99 | 2 x 99 | 1 x 99 | 5 |
| | Total | 602 | 602 | 503 | |

`2 x 100` means 2 idle cycles, 100 times. The log gives 1202 retired
instructions and the same number of cycles as the counters.

- Event 8 = 2 + 200 + 200 + 2 = 404 on every variant.
- Event 5 is the only number that depends on the variant.

## 5. What Each csrr Costs

Each csrr costs 4 cycles that count as "other":

- 2 cycles before it. It waits in ID until EX and MEM are empty.
- 2 cycles after it. The next instruction stays in ID until the csrr has
  committed in MEM.

The cost is the same on all three variants. Forwarding cannot help, because the
wait is not for a value.

## 6. Why the Wait of the add Is Not a Load-Use Stall

The add reads a3, which the csrr writes, so there is a data dependency. But the
add waits for the csrr to commit, and it would wait the same way if it did not
read a3.

Event 4 is 0 on every variant, also on Stall, which has no forwarding. The
hardware makes this choice in `CPU.scala`: a bubble counts as a load-use stall
only when ID is not waiting for serialization.

```scala
Mux(hazard.io.stall && !serial_wait && !behind_serial, HpmEvents.LoadUseStall.U, HpmEvents.Other.U)
```

When the add leaves ID, the csrr is in WB, so a3 can be read at once and no data
stall is added after the serialization.
