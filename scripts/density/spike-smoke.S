# SPDX-License-Identifier: MIT
# One push and one pop on Spike: exit code 0 if the frame and the registers are
# right, 1 if a value is wrong, 2 if an instruction traps.

        .option norelax
        .text
        .globl _start
_start:
        la      t0, trapped
        csrw    mtvec, t0
        la      sp, frame_top
        li      ra, 0x101
        li      s0, 0x200
        li      s11, 0x211
        cm.push {ra, s0-s11}, -64
        la      t0, frame_top - 64
        bne     sp, t0, wrong
        lw      t1, 60(sp)              # s11 at the top, ra at the bottom
        bne     t1, s11, wrong
        lw      t1, 16(sp)
        bne     t1, s0, wrong
        lw      t1, 12(sp)
        bne     t1, ra, wrong
        li      ra, 0
        li      s0, 0
        li      s11, 0
        cm.pop  {ra, s0-s11}, 64
        la      t0, frame_top
        bne     sp, t0, wrong
        li      t1, 0x101
        bne     ra, t1, wrong
        li      t1, 0x200
        bne     s0, t1, wrong
        li      t1, 0x211
        bne     s11, t1, wrong
        li      a0, 0
        j       finish
wrong:  li      a0, 1
        j       finish
        .balign 4
trapped:
        li      a0, 2
finish: slli    a0, a0, 1               # tohost: exit code * 2 + 1
        ori     a0, a0, 1
        la      t0, tohost
        sw      a0, 0(t0)
        sw      zero, 4(t0)
1:      j       1b

        .data
        .balign 16
        .space  128
frame_top:
        .balign 64
        .globl  tohost
tohost: .dword  0
        .balign 64
        .globl  fromhost
fromhost: .dword 0
