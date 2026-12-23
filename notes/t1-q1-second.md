# T1 Q1: Second UART divider prediction

## Choice

I chose divider = 10 because it is twice the original divider. I expect more polling because the UART sends characters more slowly.

## Model

`cycles = instret = 36408 + 7R`

The base count is 33624, plus 12 extra instructions for each of the 232 characters. Each additional polling iteration adds 7 instructions.

## Assumption

The program itself does not change when the divider changes. I assume the original instruction gaps stay the same, and only the extra polling count changes.

## Data

The data comes from the divider = 5 retire log, with 232 characters and 94 extra polling iterations.

N is the cumulative number of characters, and S is the sum of the original instruction gaps, both measured from the start of each group to the point with the largest estimated waiting time.

I start a new group when the gap is at least 909 cycles and take the largest cumulative waiting time in each group.

```shell
awk '/mem=r:10000008/{r++}
     /mem=w:10000000/{n++; e=r-1; print n, NR, NR-p, e, NR-p-7*e; p=NR; r=0}' \
  q1-div5.retire.log > gaps.txt

awk 'NR==1 || $5>=101 {if (NR>1) print s"-"e, n, g, sum; s=$1; e=$1; n=1; g=$5; sum=0; next}
     {e=$1; n++; sum+=$5}
     END {print s"-"e, n, g, sum}' gaps.txt > groups.txt

awk 'NR==1 || $3>=909 {if (NR>1) print "----"; N=$2; S=$4; print $1, N, S; next}
     {N+=$2; S+=$3+$4; print $1, N, S}' groups.txt
```

## Derivation

The UART can hold 9 characters: 8 in the FIFO and 1 being transmitted. Each character takes `10 × 10 + 1 = 101` cycles, so I use `9 × 101 = 909` cycles as the approximate gap for separating groups.

I subtract the original program time from the UART service time to estimate the extra waiting cycles. If the result is negative, no extra waiting is needed in the model.

`W = max(0, (N - 9) × 101 - S)`

| Group | N | S | Waiting cycles |
|---|---:|---:|---:|
| A | 155 | 7183 | 7563 |
| B | 27 | 1556 | 262 |
| C | 15 | 373 | 233 |
| D | 21 | 517 | 695 |

`R ≈ (7563 + 262 + 233 + 695) / 7 ≈ 1250`

`cycles = instret ≈ 36408 + 7 × 1250 = 45158`

## Prediction

- Extra polling iterations: 1250
- cycles: 45158
- instret: 45158
- Hardware stall cycles: 0

I expect the CPU to keep executing polling instructions instead of stalling.

## Expected error

For divider = 5, the model predicted about 88 extra polling iterations, but the actual result was 94. I expect the actual count to be slightly higher than my prediction because polling happens in steps of 7 cycles.
