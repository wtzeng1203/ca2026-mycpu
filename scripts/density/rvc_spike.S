# SPDX-License-Identifier: MIT
# Runs every halfword that is not the start of a 32-bit instruction, one at a
# time, and writes what happened to result[halfword] (see rvc_spike.py).
#
# The halfword is written to `slot`, between c.ebreak instructions, and every
# register points to `pool`. The pool is full of SAFE, which is an address in the
# c.ebreak area and also starts with a c.ebreak. So a load, a store, a jump or
# a return always ends at a c.ebreak. A jump to itself ends with the timer.

        .equ    SAFE, 0x80009002        # low half: c.ebreak
        .equ    POOL_BELOW, 128         # bytes that one instruction can reach
        .equ    POOL_ABOVE, 512
        .equ    MTIMECMP, 0x02004000
        .equ    MTIME, 0x0200bff8
        .equ    WAIT, 60                # above 50, the step in which Spike moves mtime

        .equ    TRAPPED, 1              # illegal instruction at the halfword itself
        .equ    EXECUTED, 2
        .equ    UNEXPECTED, 3

        .option norvc
        .option norelax
        .text
        .globl  _start
_start:
        la      t0, trap
        csrw    mtvec, t0
        li      t0, 0x80                # MTIE
        csrw    mie, t0
        la      t0, current
        sw      zero, 0(t0)

run:                                    # t1 = the halfword
        la      t0, current
        lw      t1, 0(t0)
        la      t0, slot
        sh      t1, 0(t0)
        fence.i
        csrw    mepc, t0
        la      t0, pool - POOL_BELOW
        la      t1, pool + POOL_ABOVE
        li      t2, SAFE
1:      sw      t2, 0(t0)
        addi    t0, t0, 4
        bltu    t0, t1, 1b
        li      t0, MTIME
        lw      t1, 0(t0)
        addi    t1, t1, WAIT
        li      t0, MTIMECMP
        sw      t1, 0(t0)
        sw      zero, 4(t0)
        li      t0, 0x1880              # MPP = M, MPIE = 1
        csrw    mstatus, t0
        csrr    t1, minstret
        la      t0, started
        sw      t1, 0(t0)
        la      x31, pool
        .irp    r, 1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30
        mv      x\r, x31
        .endr
        mret

        .balign 4
trap:
        csrr    t0, mcause
        csrr    t1, mepc
        csrr    t2, minstret
        la      t3, slot
        li      t4, UNEXPECTED
        li      t5, 2                   # illegal instruction
        bne     t0, t5, 1f
        bne     t1, t3, record          # illegal, but at another address
        li      t4, TRAPPED
        j       record
1:      li      t5, 3                   # c.ebreak
        beq     t0, t5, 2f
        li      t5, 0x80000007          # timer: only a loop runs this long
        bne     t0, t5, record
        la      t5, started
        lw      t5, 0(t5)
        sub     t2, t2, t5
        li      t5, 1000
        bltu    t2, t5, record
2:      li      t4, EXECUTED
record:
        la      t0, current
        lw      t1, 0(t0)
        la      t2, begin_signature
        add     t2, t2, t1
        sb      t4, 0(t2)
next:
        addi    t1, t1, 1
        andi    t2, t1, 3
        li      t3, 3
        beq     t2, t3, next            # long
        sw      t1, 0(t0)
        li      t2, 0x10000
        bltu    t1, t2, run
        la      t0, tohost
        li      t1, 1
        sw      t1, 0(t0)
        sw      zero, 4(t0)
1:      j       1b

        .org    0x8000                  # 8 KiB of c.ebreak; a jump reaches 2 KiB
        .fill   0x600, 2, 0x9002
slot:   .2byte  0
        .fill   0x9ff, 2, 0x9002

        .org    0xc000
pool:
        .org    0xd000
current: .word  0
started: .word  0

        .balign 64
        .globl  tohost
tohost: .dword  0
        .balign 64
        .globl  fromhost
fromhost: .dword 0
        .balign 64
        .globl  begin_signature
        .globl  end_signature
begin_signature:                        # result[65536]
        .skip   0x10000
end_signature:
