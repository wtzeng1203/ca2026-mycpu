# T5.Q1 - The Price of the Bus: Measurement

The prediction is in `notes/t5-q1.md` (commit 89be04c), pushed before these runs.

## 1. Commands

Run in `5-soc/`:

```shell
make bench-one VARIANT=Stall BENCH_OUT=../build/t5-q1-stall.csv
make bench-one VARIANT=Forward BENCH_OUT=../build/t5-q1-forward.csv
```

The benchmark is `qrcode-table-M`, built for `rv32im_zicsr`.

## 2. Prediction and Measurement

### Stall

| Counter | T4 | Predicted | Measured | Difference |
| --- | ---: | ---: | ---: | ---: |
| hpm_instret | 637732 | 637732 | 637732 | 0 |
| hpm1 | 92548 | 92548 | 92548 | 0 |
| hpm2 | 83770 | 83770 | 83770 | 0 |
| hpm3 | 0 | 0 | 0 | 0 |
| hpm4 | 394320 | 390250 | 390250 | 0 |
| hpm5 | 167540 | 167540 | 167540 | 0 |
| hpm6 | 0 | 83770 | 83770 | 0 |
| hpm7 | 0 | 133679 | 133679 | 0 |
| hpm8 | 34 | 34 | 34 | 0 |
| hpm_cycles | 1292174 | 1505553 | 1505553 | 0 |
| CPI | 2.026 | 2.361 | 2.361 | 0 |

### Forward

| Counter | T4 | Predicted | Measured | Difference |
| --- | ---: | ---: | ---: | ---: |
| hpm_instret | 637732 | 637732 | 637732 | 0 |
| hpm1 | 92548 | 92548 | 92548 | 0 |
| hpm2 | 83770 | 83770 | 83770 | 0 |
| hpm3 | 0 | 0 | 0 | 0 |
| hpm4 | 43225 | 43225 | 43225 | 0 |
| hpm5 | 167540 | 167540 | 167540 | 0 |
| hpm6 | 0 | 83770 | 83770 | 0 |
| hpm7 | 0 | 133679 | 133679 | 0 |
| hpm8 | 34 | 34 | 34 | 0 |
| hpm_cycles | 941079 | 1158528 | 1158528 | 0 |
| CPI | 1.476 | 1.817 | 1.817 | 0 |

`hpm2` and `hpm3` count occurrences. They are not part of the partition.

Partition check:

- Stall: 1505553 - 637732 = 867821
  = 92548 + 390250 + 167540 + 83770 + 133679 + 34
- Forward: 1158528 - 637732 = 520796
  = 92548 + 43225 + 167540 + 83770 + 133679 + 34

The identity holds for both variants.

## 3. What the Bus Costs

Change from T4 to T5:

| Event | Stall, cycles | Stall, CPI | Forward, cycles | Forward, CPI | Reason |
| --- | ---: | ---: | ---: | ---: | --- |
| hpm4 | -4070 | -0.006 | 0 | 0.000 | Stalls hidden by a D-side wait |
| hpm6 | +83770 | +0.131 | +83770 | +0.131 | One wait for each taken branch or jump |
| hpm7 | +133679 | +0.210 | +133679 | +0.210 | One wait for each load and store |
| Total | +213379 | +0.335 | +217449 | +0.341 | |
| Increase | 16.5% | | 23.1% | | |

The other events do not change. The data side costs more than the instruction
side, because every load and store waits, but the fetch unit only waits after a
redirect.

## 4. Why the Two Variants Differ by 4070 Cycles

Both variants run the same instructions, so they have the same number of memory
accesses and redirects, and the same `hpm6` and `hpm7`. Only `hpm4` behaves
differently.

- P, X, C: C uses the result of P, and X is a load or store that C does not
  depend on. In Stall, C waits one cycle for P to reach WB. On T5, X waits in MEM
  during that cycle. EX is empty, so C can still enter EX. C reaches MEM in the
  same cycle as on T4, and the cycle is counted in `hpm7` instead of `hpm4`. This
  happens 4070 times.
- In Forward, C takes the result of P by forwarding, so this stall does not exist
  and there is nothing to hide.
- X, C: C uses the value that X loads. C has to wait until X has its data, so the
  wait of X also delays C and nothing is hidden. This happens 43225 times. It
  costs two stall cycles in Stall and one in Forward.

This gives 217449 - 213379 = 4070.

## 5. Events That Do Not Overlap

- `hpm5` and `hpm6`: a branch in EX redirects only when `mem_free` is high, so its
  bubbles start after the older access has finished.
- `hpm1`: a division directly behind a load or store would hide one cycle, but
  this region has no such sequence (`mem_then_div` is 0).
- `hpm8`: when a CSR instruction at a jump target reaches ID, the jump is already
  in WB, so the extra fetch wait does not change its cost.

## 6. Conclusion

The measurement agrees with the prediction in every counter on both variants. The
cost of the bus is one cycle for each load, store, and taken branch or jump, minus
the stall cycles that a D-side wait already covers.
