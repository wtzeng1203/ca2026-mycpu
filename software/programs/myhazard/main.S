// SPDX-License-Identifier: MIT
// T4 Q2: two producers and one consumer in a loop.

    .text
    .globl main
    .type main, @function
main:
    addi    sp, sp, -16
    sw      ra, 12(sp)
    sw      s0, 8(sp)
    li      t1, 7
    li      t0, 100             // loop count
loop:
    nop                         // no older producer nearby
    nop
    nop
    nop
    add     a1, t1, t1          // producer 1
    add     a2, t1, t1          // producer 2
    add     s0, a1, a2          // consumer
    addi    t0, t0, -1          // far enough from bnez: no extra stall
    nop
    nop
    nop
    nop
    bnez    t0, loop
    la      a0, message
    call    puts
    li      a0, 0
    lw      s0, 8(sp)
    lw      ra, 12(sp)
    addi    sp, sp, 16
    ret
    .size main, . - main

    .section .rodata
message:
    .string "myhazard: done"
