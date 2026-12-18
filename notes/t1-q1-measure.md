# T1 Q1 measurement: the UART as console, divider 5

Prediction: notes/t1-q1.md, pushed before this run
(run stamp: pred=T1.Q1@70e03e1b5c).

## Commands (in 1-single-cycle/)

    make verilator UART_DIVIDER=5
    make -C ../software strings CONSOLE_UART=1 BUILD=../build/uart
    make sim UART_DIVIDER=5 ELF=../build/uart/sw/mycpu/rv32i/strings.elf \
      SIM_ARGS=+retire-log=q1.log
    grep -c '^idle' q1.log            # 0
    grep -c 'mem=w:10000000' q1.log   # TXDATA writes: 232
    grep -c 'mem=r:10000008' q1.log   # STATUS reads: 326

（貼 harness 最後一行，原樣複製）

## Result

| | SimCtrl console | UART console, divider 5 |
|---|---:|---:|
| cycles | 33624 | 37066 |
| instret | 33624 | 37066 |
| idle lines | - | 0 |
| TXDATA writes / STATUS reads | - | 232 / 326 |

## Did the core wait?

Not in hardware: cycles = instret and the retire log has no idle line,
so no store to TXDATA was ever held. `uart_putc` reads STATUS until
TX_READY is 1 before it writes TXDATA, so the write always finds room in
the FIFO.

The software waited instead: 326 - 232 = 94 STATUS reads found TX_READY
= 0 and were repeated. The wait shows up as extra polling instructions,
not as cycles without a record.

## Where the 3442 extra instructions come from

（貼兩段 objdump，附位址：SimCtrl 的 platform_putchar；UART 的
platform_putchar + uart_putc）

| Path | Instructions per character |
|---|---:|
| SimCtrl platform_putchar | 4 |
| UART, ready at the first read (uart_status inlined) | 16 |
| each extra polling iteration | +7 |

    (16 - 4) x 232 = 2784   fixed cost of the UART driver
    7 x 94         =  658   repeated polling
    total          = 3442 = 37066 - 33624

So for this program: cycles = instret = 36408 + 7R, where R is the number
of extra polls and the only term that depends on the divider.

## Where the polling happens

| Retire-log line | Extra polls | Output |
|---:|---:|---|
| 307 | 59 | strings: .rodata is l... |
| 7463 | 20 | ...ha-echo, checksum=0x... |
| 36724 | 15 | 18446744073709551615 |

A character takes 10 x 5 = 50 cycles. The program averages about 145
instructions per character (33624 / 232), but these three stretches print
characters back to back in fewer than 50 instructions each, for longer
than the FIFO (8 entries plus the one being sent) can absorb. Polling
depends on the local output rate, not on the average.

## Prediction vs measurement

| | Predicted | Measured |
|---|---|---|
| core waiting cycles | 0 | 0 |
| cycles = instret | yes | yes |
| counts above 33624 | yes | +3442 |
| extra polling | limited, in bursts | 94, in three bursts |

The prediction gave no exact count; the measurement adds the per-character
cost (16 and 7 instructions) and the model above, which I use to predict
the second divider.
