# T1 Q2: Quicksort on a 512 KiB RAM Measurement

## Parameters

My assigned parameter from `make my-params` is:

- RAM_BYTES = 524288 (512 KiB)

My prediction is recorded in `notes/t1-q2.md`, which was
committed and pushed before running the measurements.

- Prediction commit: d1b04a6
- Run stamp: pred=T1.Q2@d1b04a647b

## Measurement Commands

I ran the following commands in `1-single-cycle/`.

```shell
make verilator RAM_BYTES=524288

make sim RAM_BYTES=524288 \
  ELF=../build/sw/mycpu/rv32i/quicksort.elf \
  SIM_ARGS=+retire-log=q2.log
```

## Measurement Results

| Item | Value |
|---|---|
| Outcome | Fault |
| Exit code | 69 |
| Halt cause | BadAddress (5) |
| Faulting PC | 0x80000194 |
| cycles | 820 |
| instret | 819 |
| Retire records | 819 |

The final simulator output is:

```text
sim: halted: cause=5 (bad-address) pc=0x80000194 cycles=820 instret=819
```

## The Last Three Retire Records

I examined the retire log and used objdump to identify
the last three instructions.

| PC | Instruction | Effect |
|---|---|---|
| 0x80000038 | `jal 80000190 <main>` | Startup code calls main |
| 0x80000190 | `addi sp,sp,-32` | Set sp to 0x803fffe0 |
| 0x80000194 | `sw s1,20(sp)` | Access 0x803ffff4 and halt |

The first 818 instructions execute without a fault.

The instruction at 0x80000190 only changes the stack
pointer register, so it does not cause a memory fault.

The next instruction, `sw s1,20(sp)`, is the first
instruction that accesses the invalid stack address.

The final retire record reports:

- next = pc
- rd = 0
- mem = -
- halt = 5

Since the instruction causes a halt, the program counter
does not advance, no register is written, and no completed
memory access is recorded.

## Where the Fault Address Comes From

The original linker script, `software/runtime/link.ld`,
assumes a RAM size of 4 MiB at line 13.

The stack top is defined at line 82 as:

    __stack_top = ORIGIN + LENGTH
                = 0x80000000 + 0x00400000
                = 0x80400000

In `crt0.S` at line 16, the startup code initializes
the stack pointer using:

```asm
la sp, __stack_top
```

Therefore, the initial stack pointer is 0x80400000.

At the beginning of main, the following instructions
adjust the stack pointer and save a register:

```asm
addi sp,sp,-32
sw   s1,20(sp)
```

The effective store address is:

    sp = 0x80400000 - 32
       = 0x803fffe0

    address = 0x803fffe0 + 20
            = 0x803ffff4

However, the actual 512 KiB RAM only covers:

    0x80000000 - 0x8007ffff

The store address 0x803ffff4 is outside this range.

The program code and static data fit inside the smaller
RAM, but the stack is located outside it.

## From the Fault Address to Exit Code 69

The fault propagates through the processor as follows:

1. Execute calculates the effective store address,
   0x803ffff4.

2. MemoryAccess checks the address alignment. The address
   is word-aligned, so `misaligned` is false and `access`
   is true. A memory request is generated.

3. DataBus checks the address against all mapped devices.
   Since the address is outside every device range,
   it enters the `otherwise` branch and immediately
   returns an error response.

4. MemoryAccess detects the error using:

       fault = access && resp.valid && error

5. CPU reports the memory stage fault as:

       stage_cause(3) = HaltCause.BadAddress

6. The instruction does not commit, and the core enters
   the halted state in the following cycle.

7. The simulator returns an exit code based on the
   numeric halt cause:

       exit code = 64 + halt cause
                 = 64 + 5
                 = 69

The program faults instead of hanging because DataBus
returns an error response immediately for an unmapped
address.

## Prediction vs Measurement

| Item | Predicted | Measured |
|---|---|---|
| Outcome | Fault | Fault |
| Instruction | Store through sp in a function prologue | `sw s1,20(sp)` in main |
| Address | Slightly below 0x80400000 | 0x803ffff4 |
| Halt cause | BadAddress (5) | BadAddress (5) |
| Exit code | 69 | 69 |

All five predicted points match the measurement.

The measurement also identifies the exact faulting
instruction, its effective address, and its position
as the 819th record.

## The Smallest Change Outside the RTL

The problem is caused by the software memory layout,
not by incorrect processor hardware.

The smallest change is to update the RAM size in
`software/runtime/link.ld` at line 13:

```diff
- LENGTH = 4M
+ LENGTH = 512K
```

The new stack top becomes:

    __stack_top = 0x80000000 + 0x00080000
                = 0x80080000

The stack grows downward from this address, so stack
memory accesses are now inside the available RAM.

The linker reserves 64 KiB for the stack:

    __heap_end = 0x80080000 - 0x00010000
               = 0x80070000

The program ends near 0x80002550, which is below
the new heap boundary. The linker assertion
`_end <= __heap_end` remains satisfied, and the
required 16-byte stack alignment is preserved.

No RTL modification is needed.

## Verification After the Linker Change

I rebuilt quicksort in a separate build directory
using the modified linker script.

```shell
make -C ../software quicksort BUILD=../build/q2

make sim RAM_BYTES=524288 \
  ELF=../build/q2/sw/mycpu/rv32i/quicksort.elf
```

The program completed successfully and produced:

```text
sorted=1 checksum=0xbbb77bac
```

The measured cycle and instruction counts are:

    cycles = 31237
    instret = 31237

## Before and After Comparison

| Item | Original 4 MiB linker | Modified 512 KiB linker |
|---|---|---|
| Hardware RAM | 512 KiB | 512 KiB |
| Stack top | 0x80400000 | 0x80080000 |
| Result | BadAddress fault | Normal completion |
| Exit code | 69 | 0 |
| Quicksort output | No result | sorted=1 checksum=0xbbb77bac |
| cycles | 820 | 31237 |
| instret | 819 | 31237 |

The successful run takes exactly 31237 cycles, matching
the default RAM result in the README.

The linker script change was temporary. After verification,
I restored it using `git restore` without committing the
modification. The RTL remains unchanged.
