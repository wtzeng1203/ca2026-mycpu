# T1 Q3: Dhrystone Loop Cost Measurement

## Parameters

My assigned parameters from `make my-params` are:

- LOOPS = 1600
- LOOPS = 800

My prediction is recorded in `notes/t1-q3.md`, which was
committed and pushed before running these measurements.

## Measurement Commands

I ran the following commands in `1-single-cycle/`.

### LOOPS = 1600

```shell
make -C ../software dhrystone LOOPS=1600 BUILD=../build/loops1600
make sim ELF=../build/loops1600/sw/mycpu/rv32i/dhrystone.elf
```

### LOOPS = 800

```shell
make -C ../software dhrystone LOOPS=800 BUILD=../build/loops800
make sim ELF=../build/loops800/sw/mycpu/rv32i/dhrystone.elf
```

### Retire Log

```shell
make sim ELF=../build/loops800/sw/mycpu/rv32i/dhrystone.elf \
  SIM_ARGS="+retire-log=q3-800.retire.log"

grep -n -E "mem=r:100010(08|0c|10|14):" q3-800.retire.log | head -20
grep -n -E "mem=r:100010(08|0c|10|14):" q3-800.retire.log | tail -20
```

## Measurement Results

| LOOPS | perf: cycles | perf: instret | cycles - instret | perf: cycles/loop | Whole run cycles |
|---|---:|---:|---:|---:|---:|
| 500 (t1.csv) | 244583 | 244582 | 1 | 489 | 276699 |
| 800 | 391283 | 391282 | 1 | 489 | 423535 |
| 1600 | 782483 | 782482 | 1 | 489 | 815119 |

For all three runs, the total number of cycles equals the
total number of retired instructions. The whole-run CPI
is therefore 1.000.

## Loop Cost and Fixed Cost

I use the linear model from my prediction:

    cycles(n) = a * n + b

where:

- a is the cycle cost per loop iteration.
- b is the fixed cycle cost outside the loop but inside
  the measured region.

Using only the two assigned measurements:

    1600a + b = 782483
     800a + b = 391283

Subtracting the two equations gives:

    a = (782483 - 391283) / (1600 - 800)
      = 391200 / 800
      = 489

Substituting a into the second equation:

    b = 391283 - 800 * 489
      = 83

Therefore, the measured model is:

    cycles(n) = 489 * n + 83

Each loop iteration costs 489 cycles, and the fixed cost
outside the loop is 83 cycles.

I then check the model using my previous measurement
with LOOPS = 500:

    cycles(500) = 489 * 500 + 83
                = 244583

This exactly matches my previous result in
`build/bench/t1.csv`, supporting the linear model across
all three loop counts.

## Reported Cycles per Loop

The reported cycles per loop includes the fixed cost:

    cycles/loop = (a * n + b) / n
                = a + b / n

For LOOPS = 1600:

    489 + 83 / 1600 = 489.051875

For LOOPS = 800:

    489 + 83 / 800 = 489.10375

The average cycle cost is slightly higher for the smaller
loop count because the fixed cost is shared by fewer
iterations.

However, `dhrystone.c` uses integer division to calculate
`perf: cycles/loop`.

Since the fixed cost is smaller than both loop counts,
the fractional part is discarded:

    floor(489 + 83 / n) = 489

Therefore, both runs report 489 cycles per loop, which
is equal to the calculated loop cost a.

The fixed cost still exists in the total cycle count,
but it is not visible in the reported integer average.

## Prediction vs Measurement

| Item | Predicted | Measured | Difference |
|---|---:|---:|---:|
| cycles (1600) | 782483 | 782483 | 0 |
| cycles (800) | 391283 | 391283 | 0 |
| instret (1600) | 782482 | 782482 | 0 |
| instret (800) | 391282 | 391282 | 0 |
| a | 489 | 489 | 0 |
| b | 83 | 83 | 0 |
| cycles/loop (1600) | 489 | 489 | 0 |
| cycles/loop (800) | 489 | 489 | 0 |
| cycles - instret | 1 | 1 | 0 |
| Start gap | 40 | 40 | 0 |
| End gap | 39 | 39 | 0 |

All measured values match my predictions exactly.

The prediction was based on the previous measurement
with LOOPS = 500, the expected constant execution cost
per iteration, and the small amount of code outside
the main loop.

Because T1 has a CPI of one for these runs, a repeated
instruction path also has a constant cycle cost.

The measured results support my assumptions that a
is an integer constant and that the fixed cost remains
unchanged across these three loop counts.

## Why Cycles and Instret Differ by One

Although the whole program has a CPI of one, the
reported cycles and instructions retired differ by one
for every loop count.

To investigate this difference, I examined the retire
log from the run with LOOPS = 800.

### Counter Read Positions

| Counter read | Start cycle | End cycle |
|---|---:|---:|
| CYCLE_LO | 11052 | 402335 |
| INSTRET_LO | 11092 | 402374 |
| Gap | 40 | 39 |

The starting gap is:

    11092 - 11052 = 40

The ending gap is:

    402374 - 402335 = 39

Using the cycle counter read positions:

    402335 - 11052 = 391283

Using the instruction counter read positions:

    402374 - 11092 = 391282

Both results exactly match the reported performance
counters.

This confirms that the measurement values correspond
to the cycles in which the low 32 bits of the counters
are read.

The instruction counter is read after the cycle counter
at both the start and the end of the measured region.
However, the starting gap is one instruction longer
than the ending gap.

Therefore:

    cycles - instret = 40 - 39 = 1

The difference comes from the measurement boundaries,
not from a stall or an extra execution cycle.

### Counter Read Implementation

Each 64-bit counter is read in the order HI, LO, HI.

In the retire log, the SimCtrl counter loads execute
at the same instruction address, 0x80000044.

The consecutive loads within each counter read are
five cycles apart.

This is because the program is compiled with
`-fno-inline`, so `mmio_read32` is called as a separate
function instead of being expanded directly.

## The Extra Instruction in the Disassembly

To find the reason for the different counter read gaps,
I compared the instructions between `read_cycle` and
`read_instret` at the start and end of the measured
region.

### Start

The relevant instructions are:

```asm
mv  s11,a0
sw  a1,4(sp)
lui s5,0x80003
jal read_instret
```

The first two instructions save the low and high parts
of the starting cycle counter.

The `lui` instruction prepares the address of a global
variable used by the main loop.

The final instruction calls `read_instret`.

### End

The corresponding instructions are:

```asm
mv  s0,a0
mv  s2,a1
jal read_instret
```

The first two instructions save the ending cycle counter,
and the final instruction calls `read_instret`.

Unlike the starting sequence, this sequence does not
contain the additional `lui` instruction.

### Explanation

The extra instruction at the start is:

```asm
lui s5,0x80003
```

The compiler schedules this loop preparation instruction
between the starting cycle and instruction counter reads.

The starting sequence therefore contains four instructions,
while the ending sequence contains three.

The remaining counter-reading instructions follow the same
execution path. This explains why the starting gap is
40 instructions and the ending gap is 39 instructions.

Since this extra instruction is outside the main loop,
its effect does not depend on the number of iterations.

The constant difference of one between cycles and instret
is therefore caused by compiler instruction scheduling
and the different measurement boundaries, rather than
by the processor hardware.

## Conclusion

The two measurements give a loop cost of 489 cycles and
a fixed cost of 83 cycles, exactly matching my prediction.

The linear model also matches the previous measurement
with LOOPS = 500.

Both assigned loop counts report 489 cycles per loop
because integer division discards the fractional
contribution of the fixed cost.

The constant difference of one between cycles and instret
comes from the extra `lui` instruction scheduled between
the starting counter reads. The retire log and disassembly
confirm that this difference is caused by the measurement
boundaries rather than a processor stall.

All measured results agree with my original prediction.
