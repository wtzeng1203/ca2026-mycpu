# T5.Q3 - A Device Access: Measurement

The prediction is in `notes/t5-q3.md` (commit 10896df), pushed before the first
run of the program (commit 8be090e).

## 1. Command

Run in `5-soc/`:

```shell
make sim VARIANT=Forward ELF=../build/sw/mycpu/rv32im_zicsr/mystore.elf \
  SIM_ARGS="+retire-log=$HOME/hw3-logs/t5-q3.retire.log +trace=../build/t5-q3.fst"
```

The stamp of the run is `head=10896df368a0`, without a `+`. The whole program
takes 36209 cycles and retires 16346 instructions.

## 2. Prediction and Measurement

Forward, `RAM_WAIT` = 0, 100 stores in each loop:

| Counter | PUTC predicted | PUTC measured | RAM predicted | RAM measured |
| --- | ---: | ---: | ---: | ---: |
| minstret | 308 | 308 | 307 | 307 |
| event 1 | 0 | 0 | 0 | 0 |
| event 2 | 101 | 101 | 101 | 101 |
| event 3 | 0 | 0 | 0 | 0 |
| event 4 | 0 | 0 | 0 | 0 |
| event 5 | 202 | 202 | 202 | 202 |
| event 6 | 101 | 101 | 101 | 101 |
| event 7 | 200 | 200 | 100 | 100 |
| event 8 | 2 | 2 | 2 | 2 |
| mcycle | 813 | 813 | 712 | 712 |

Every counter equals the prediction. The program also prints the 100 characters
and, for both loops, `the partition is exact, 0 traps`:

- PUTC: 813 - 308 = 505 = 202 + 101 + 200 + 2
- RAM: 712 - 307 = 405 = 202 + 101 + 100 + 2

## 3. Cycles per Store

| | PUTC | RAM |
| --- | ---: | ---: |
| D-side wait per store (event 7 / 100) | 2 | 1 |
| Cycles in MEM per store | 3 | 2 |
| Cycles per iteration with a taken branch | 8 | 7 |

The retire log shows the same distance between two stores (cycles counted from
0):

| Loop | Cycles in which stores finish | Distance |
| --- | --- | ---: |
| PUTC | 210, 218, 226 | 8 |
| RAM | 18884, 18891 | 7 |

The two loops differ by 813 - 712 = 101 cycles: 100 stores with one more waiting
cycle each, and one more instruction that prepares the PUTC address.

## 4. One Device Store, Cycle by Cycle

Signals of the data master. t is the cycle in which the store enters MEM.

| Cycle | AW valid | AW ready | W valid | W ready | B valid | B ready | What happens |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| t | 1 | 1 | 1 | 1 | 0 | 1 | AW and W are transferred |
| t+1 | 0 | 0 | 0 | 0 | 0 | 1 | SimCtrl sees the request |
| t+2 | 0 | 0 | 0 | 0 | 1 | 1 | B is transferred, the store finishes |

For comparison, one RAM store:

| Cycle | AW valid | AW ready | W valid | W ready | B valid | B ready | What happens |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| t | 1 | 1 | 1 | 1 | 0 | 1 | AW and W are transferred |
| t+1 | 0 | 1 | 0 | 0 | 1 | 1 | B is transferred, the store finishes |

The counters and the retire log confirm the number of cycles. The READY values
come from reading `Axi4LiteXbar.scala` and `MemPortSlave.scala`; I did not check
them in the waveform.

## 5. Where the Difference Comes From

- `MemPortSlave` adds the cycle. It takes AW and W into one-entry buffers in cycle
  t and shows the request to the device in cycle t+1. SimCtrl answers at once, but
  the answer goes through a register, so B is valid in cycle t+2. The RAM is an
  AXI4-Lite slave itself and gives B in cycle t+1.
- The crossbar adds no cycle for either target, because the decoder and the
  arbiter are combinational. It only decides READY:
  - In t+1 of the device store, AW ready and W ready are 0, because the write is
    still outstanding.
  - In t+2 of the device store, AW ready is 0. Both masters share the device port,
    and the arbiter does not give it to the data master while its AW valid is 0.
  - In t+1 of the RAM store, AW ready is 1. The data master has its own RAM port,
    without an arbiter, and the B transfer makes room for the next write.
  - W ready is 0 without an AW, because W carries no address and the decoder does
    not know the target yet.

## 6. Why the Wait Is Not Hidden

The loop is `sw`, `addi`, `bnez`. No instruction behind the store waits for an
older one, because `bnez` gets the result of `addi` by forwarding. The branch
redirects only after the store has left MEM. There is no empty cycle that the
D-side wait could cover, so the full difference shows in `mcycle`.

## 7. Conclusion

A PUTC store takes one cycle more than a RAM store. The cycle is spent in the
buffer of `MemPortSlave`, not in the crossbar.
