# T1 Q1 measurement: second divider, 10

Prediction: notes/t1-q1-second.md, commit 169236a, pushed before this run.

## Commands (in 1-single-cycle/)

```shell
make verilator UART_DIVIDER=10
make sim UART_DIVIDER=10 ELF=../build/uart/sw/mycpu/rv32i/strings.elf \
  SIM_ARGS=+retire-log=../build/q1-div10.log
grep -c '^idle' ../build/q1-div10.log            # 0
grep -c 'mem=w:10000000' ../build/q1-div10.log   # 232
grep -c 'mem=r:10000008' ../build/q1-div10.log   # 1489
```

    cycles=45207 instret=45207

## Prediction vs measurement

| Item | Predicted | Measured | Difference |
|---|---:|---:|---:|
| Extra polls (R) | 1250 | 1257 | +7 |
| cycles | 45158 | 45207 | +49 |
| instret | 45158 | 45207 | +49 |
| idle lines | 0 | 0 | 0 |

| Group | Characters | Predicted polls | Measured polls |
|---|---|---:|---:|
| A | 1-155 | 1080.4 | 1082 |
| B | 156-196 | 37.4 | 39 |
| C | 197-211 | 33.3 | 35 |
| D | 212-232 | 99.3 | 101 |

## Explanation

Each extra polling iteration takes 7 instructions. The actual result has 7
more polling iterations than predicted, which explains the difference of 49
cycles.

Each group has about 1.6 to 1.7 more polling iterations than predicted,
regardless of its size. This suggests that the error mainly comes from the
timing at the start and end of each group, rather than accumulating with each
character.

The CPU keeps executing polling instructions instead of stalling, so cycles
still equals instret. The first waiting character changes from 14 to 11
because the slower UART causes the FIFO to fill earlier.

## Writing TXDATA without reading STATUS

`instret` decreases because the program no longer executes polling instructions.

When the FIFO is full, the `sw` must wait. These waiting cycles count in `cycles` but not in `instret`, so `cycles > instret` and the retire log shows idle lines. Total cycles decrease less because the UART transmission speed stays the same.

Two exercises ensure that every character is printed:

- Exercise 1.6 (`MemoryAccess`): `done` prevents the CPU from completing the store too early.
- Exercise 1.7 (`DataBus`): `resp.valid` tells the CPU when the UART has accepted the write.

If 1.7 is incorrect, the CPU may move on before the UART accepts the write, causing lost characters.
