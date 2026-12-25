# T5.Q2 - RAM Wait States: Measurement

The prediction is in `notes/t5-q2.md` (commit 7a81986), pushed before the first
run with wait states.

## 1. Commands

Run in `5-soc/`:

```shell
make bench-one RAM_WAIT=4 VARIANT=Forward BENCH_OUT=../build/t5-q2.csv
make sim RAM_WAIT=4 VARIANT=Forward \
  ELF=../build/sw/mycpu/rv32im_zicsr/duremark.elf \
  SIM_ARGS="+retire-log=$HOME/hw3-logs/t5-q2-wait.retire.log"
make sim RAM_WAIT=4 VARIANT=Forward MAX_CYCLES=53838 \
  ELF=../build/sw/mycpu/rv32im_zicsr/duremark.elf \
  SIM_ARGS="+trace=../build/t5-q2.fst +trace-start=53812"
```

Prediction check printed by make:

```
PREDICT T5.Q2: notes/t5-q2.md at 7a81986f06, pushed
```

## 2. Prediction and Measurement

DureMark, `rv32im_zicsr`, Forward:

| Counter | RAM_WAIT = 0 | Predicted | Measured | Difference |
| --- | ---: | ---: | ---: | ---: |
| hpm_instret | 921147 | 921147 | 921147 | 0 |
| hpm1 | 0 | 0 | 0 | 0 |
| hpm2 | 142033 | 142033 | 142033 | 0 |
| hpm3 | 0 | 0 | 0 | 0 |
| hpm4 | 59183 | 59183 | 59183 | 0 |
| hpm5 | 284066 | 284066 | 284066 | 0 |
| hpm6 | 142033 | 2521329 | 2521329 | 0 |
| hpm7 | 330135 | 1650675 | 1650675 | 0 |
| hpm8 | 52 | 0 | 0 | 0 |
| hpm_cycles | 1736616 | 5436400 | 5436400 | 0 |
| CPI | 1.885 | 5.902 | 5.902 | 0 |

Partition check:

- hpm_cycles - hpm_instret = 5436400 - 921147 = 4515253
- 0 + 59183 + 284066 + 2521329 + 1650675 + 0 = 4515253

The identity holds.

## 3. CPI Change by Event

| Event | Change in cycles | Change in CPI | Reason |
| --- | ---: | ---: | --- |
| hpm4 | 0 | 0.000 | A load-use pair still costs one bubble |
| hpm5 | 0 | 0.000 | A redirect still makes two flush bubbles |
| hpm6 | +2379296 | +2.583 | Each fetch takes five cycles instead of one |
| hpm7 | +1320540 | +1.434 | Each load and store waits five cycles instead of one |
| hpm8 | -52 | 0.000 | Slow fetches hide the CSR serialization |
| Total | +3699784 | +4.016 | 1.885 to 5.902 (rounded) |

The run takes 3.13 times as many cycles. Instruction fetch is the limit: the
instruction master has one read in flight, so it gets one word every five cycles
even in straight-line code.

## 4. Data Waits Are Mostly Hidden

The loads and stores wait for 1650675 cycles, but they add only 120500 cycles to
the total:

| Part | Fetches | Cycles |
| --- | ---: | ---: |
| Retired instructions | 921147 | 4605735 |
| One wrong-path fetch for each redirect | 142033 | 710165 |
| Extra wrong-path fetches of late redirects | 24100 | 120500 |
| Total | 1087280 | 5436400 |

A load or store keeps MEM busy while the core has no instruction to put there
anyway. The wait is then counted in `hpm7` instead of `hpm6`, because a D-side
wait comes first in the partition. The total grows only when the wait delays a
taken branch or jump by three cycles or more, so that it misses a fetch slot.

## 5. One Fetch and One Load in the Waveform

`build/t5-q2.fst`, the AXI4-Lite read channels of both masters. X is
`lw a5,4(sp)` at 80000280, and Y (`li a3,0`) and Z (`li a4,0`) are the next two
instructions.

| Read | Address | AR transfer | R valid | Cycles |
| --- | --- | ---: | ---: | ---: |
| Fetch of Y | 80000284 | 53816 | 53821 | 5 |
| Load of X | 803fffa4 | 53819 | 53824 | 5 |

| Cycle | Instruction master | Data master |
| --- | --- | --- |
| 53816 | AR for Y, R of X | - |
| 53817 - 53818 | waits for Y | - |
| 53819 | waits for Y | AR for the load, X enters MEM |
| 53820 | waits for Y | waits for the load |
| 53821 | R of Y, AR for Z | waits for the load |
| 53822 - 53823 | waits for Z | waits for the load |
| 53824 | waits for Z | R of the load, X retires |

- Both reads take 1 + RAM_WAIT = 5 cycles from AR to R.
- The next fetch starts in the cycle in which the previous word arrives.
- Each master has its own RAM port, so the fetch and the load overlap.

The retire log shows the effect on the pipeline (cycles counted from 0, as in the
waveform):

| Instruction | Retires in | Idle before |
| --- | ---: | ---: |
| X | 53824 | 14 |
| Y | 53825 | 0 |
| Z | 53829 | 3 |

Without the load, Y would retire in cycle 53824. It is one cycle late, but Z is
on time, as predicted in `notes/t5-q2.md`.

## 6. Conclusion

The measurement agrees with the prediction in every counter. With four wait
states the CPI depends mainly on the number of fetches, including the wrong-path
ones, and not on the number of loads and stores.
