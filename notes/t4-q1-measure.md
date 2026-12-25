# T4.Q1 - Memory Wait State Measurement

The prediction is in `notes/t4-q1.md` (commit 7a08b8f), pushed before the first
run with wait states.

## 1. Commands

Run in `4-pipeline/`:

```shell
make bench-one I_WAIT=1 D_WAIT=1 VARIANT=EarlyBranch BENCH_OUT=../build/q1.csv
make sim I_WAIT=1 D_WAIT=1 VARIANT=EarlyBranch \
  ELF=../build/sw/mycpu/rv32im_zicsr/dhrystone.elf \
  SIM_ARGS="+retire-log=$HOME/hw3-logs/t4-q1-wait.retire.log"
```

Prediction check printed by make:

```
PREDICT T4.Q1: notes/t4-q1.md at 7a08b8fd3c, pushed
```

## 2. Result

Dhrystone, `rv32im_zicsr`:

| Item | Default | I_WAIT = 1, D_WAIT = 1 |
| --- | ---: | ---: |
| cycles | 321538 | 441042 |
| instret | 243020 | 243020 |
| CPI | 1.323 | 1.815 |
| DMIPS/MHz x 1000 | 885 | 645 |

The instruction count is the same, so both runs do the same work.

## 3. Prediction and Measurement

| Counter | Default | Predicted | Measured | Difference |
| --- | ---: | ---: | ---: | ---: |
| hpm_instret | 243041 | 243041 | 243041 | 0 |
| hpm1 | 0 | 0 | 0 | 0 |
| hpm2 | 43509 | 43509 | 43509 | 0 |
| hpm3 | 0 | 0 | 0 | 0 |
| hpm4 | 35000 | 35000 | 35000 | 0 |
| hpm5 | 43509 | 23009 | 23009 | 0 |
| hpm6 | 0 | 43509 | 43509 | 0 |
| hpm7 | 0 | 96503 | 96503 | 0 |
| hpm8 | 32 | 32 | 28 | -4 |
| hpm_cycles | 321582 | 441094 | 441090 | -4 |
| CPI | 1.323 | 1.815 | 1.815 | 0 |

Partition check:

- hpm_cycles - hpm_instret = 441090 - 243041 = 198049
- 0 + 35000 + 23009 + 43509 + 96503 + 28 = 198049

The identity holds.

## 4. CPI Change by Event

| Event | Change in cycles | Change in CPI | Reason |
| --- | ---: | ---: | --- |
| hpm4 | 0 | 0.000 | No load-use bubble is hidden |
| hpm5 | -20500 | -0.084 | Flush bubbles hidden by a D-side wait |
| hpm6 | +43509 | +0.179 | One wait for each redirect |
| hpm7 | +96503 | +0.397 | One wait for each RAM access |
| hpm8 | -4 | 0.000 | See section 5 |
| Total | +119508 | +0.492 | 1.323 to 1.815 |

The data side costs more than the instruction side. Every load and store waits,
but the instruction side only waits after a redirect.

## 5. The Difference of 4 Cycles in hpm8

The prediction assumed that hpm8 stays at 32. It is 28.

The idle cycles before each CSR instruction in the measured region, from the
retire logs of both runs:

| pc | Instruction | Jump target | Idle, default | Idle, with waits |
| --- | --- | --- | ---: | ---: |
| 80000044 | csrr cycleh | yes | 2 | 2 |
| 80000048 | csrr cycle | no | 2 | 2 |
| 8000004c | csrr cycleh | no | 2 | 2 |
| 80000058 | csrr instreth | yes | 2 | 2 |
| 8000005c | csrr instret | no | 2 | 2 |
| 80000060 | csrr instreth | no | 2 | 2 |
| 80002010 | csrw mcountinhibit | no | 2 | 2 |

The first six run twice, before and after the benchmark loop. This gives 13 CSR
instructions, and 4 of them are the target of a taken jump.

A normal jump target gets one more idle cycle with I_WAIT = 1. These four do
not. J is the jump and C is the csrr at its target:

| Cycle | Default | With I_WAIT = 1 |
| --- | --- | --- |
| t | J in ID | J in ID |
| t+1 | J in EX, ID empty (flush) | J in EX, ID empty (flush) |
| t+2 | J in MEM, C waits in ID (serialization) | J in MEM, ID empty (I-side wait) |
| t+3 | J in WB, C leaves ID | J in WB, C enters and leaves ID |

A CSR instruction leaves ID only when EX and MEM are empty. In the default run C
arrives at t+2 and waits one cycle for J. With the wait state C arrives at t+3,
when J has already left MEM, so it does not wait.

The same cycle changes from "other" (hpm8) to "I-side wait" (hpm6):

- hpm8: 32 - 4 = 28
- hpm6 still counts one wait for all 43509 redirects, including these four.
- hpm_cycles: 441094 - 4 = 441090

The prediction for hpm6 was correct. The missing part was that an I-side wait can
also overlap with serialization, not only a D-side wait with a flush.

## 6. Fetch Depth

The measured hpm6 is exactly 43509, one for each redirect. If four entries were
not enough for I_WAIT = 1, the fetch unit would also wait during straight-line
code, and hpm6 would be larger.

This agrees with the predicted depth of I_WAIT + 2 = 3, which is less than 4.
