// SPDX-License-Identifier: MIT
// quiz-arith: write the routines of Problem C of the quiz here, in RV32I
// assembly. The contracts are in quiz-arith.h; the checks in main.c say what each
// routine must compute, and `make -C <task> quiz` prints what it costs.
//
// Rules: base RV32I only (no M, no CSR, no ecall: scripts/quiz-check.py reads this
// object file); a0 and a1 carry the arguments and the results; s0 to s11 and sp
// must come back as they were; a routine may call another one of this file.
// Every routine below returns zeros, so every check fails until you replace it.

    .text

    .globl quiz_mulu
    .type quiz_mulu, @function
quiz_mulu:                      # a0 = a * b modulo 2^32, a = a0, b = a1
    bgeu    a0, a1, 1f          # make b the smaller one: fewer rounds
    mv      t0, a0
    mv      a0, a1
    mv      a1, t0
1:  li      a2, 0               # r
    beqz    a1, 4f              # b == 0: r = 0
2:  andi    t0, a1, 1           # bit 0
    beqz    t0, 3f
    add     a2, a2, a0
3:  andi    t0, a1, 2           # bit 1 (b shifts once per round)
    slli    a0, a0, 1
    beqz    t0, 5f
    add     a2, a2, a0
5:  andi    t0, a1, 4           # bit 2
    slli    a0, a0, 1
    beqz    t0, 6f
    add     a2, a2, a0
6:  andi    t0, a1, 8           # bit 3
    slli    a0, a0, 1
    beqz    t0, 7f
    add     a2, a2, a0
7:  slli    a0, a0, 1
    srli    a1, a1, 4           # 4 bits per round
    bnez    a1, 2b
4:  mv      a0, a2
    ret
    .size quiz_mulu, .-quiz_mulu

    .globl quiz_qmul15
    .type quiz_qmul15, @function
quiz_qmul15:                    # a0 = a * b in Q15, rounded, a tie away from zero
    xor     t4, a0, a1          # bit 31 = sign of the result
    srai    t0, a0, 31
    srai    t1, a1, 31
    xor     a0, a0, t0
    sub     a0, a0, t0          # |a|
    xor     a1, a1, t1
    sub     a1, a1, t1          # |b|
    bgeu    a0, a1, 1f          # make b the smaller |x|
    mv      t0, a0
    mv      a0, a1
    mv      a1, t0
1:  li      a2, 0               # p
    beqz    a1, 4f
2:  andi    t0, a1, 1           # bit 0
    beqz    t0, 3f
    add     a2, a2, a0
3:  andi    t0, a1, 2           # bit 1
    slli    a0, a0, 1
    beqz    t0, 5f
    add     a2, a2, a0
5:  andi    t0, a1, 4           # bit 2
    slli    a0, a0, 1
    beqz    t0, 6f
    add     a2, a2, a0
6:  andi    t0, a1, 8           # bit 3
    slli    a0, a0, 1
    beqz    t0, 7f
    add     a2, a2, a0
7:  slli    a0, a0, 1
    srli    a1, a1, 4           # 4 bits per round
    bnez    a1, 2b
4:  lui     t0, 4               # 2^14
    add     a2, a2, t0
    srli    a0, a2, 15          # (p + 2^14) >> 15
    bgez    t4, 8f
    sub     a0, zero, a0        # negative result
8:  ret
    .size quiz_qmul15, .-quiz_qmul15

    .globl quiz_udivmod
    .type quiz_udivmod, @function
quiz_udivmod:                   # a0 = n / d, a1 = n % d (unsigned, d != 0)
    mv      t3, a1              # keep d: dd and the loop end use it
    # c = clz(d): 5-step binary search, shifting a1 (r overwrites it later)
    li      a4, 1               # c starts at 1: the last step subtracts bit 31
    srli    t0, a1, 16
    bnez    t0, 1f
    addi    a4, a4, 16
    slli    a1, a1, 16
1:  srli    t0, a1, 24
    bnez    t0, 2f
    addi    a4, a4, 8
    slli    a1, a1, 8
2:  srli    t0, a1, 28
    bnez    t0, 3f
    addi    a4, a4, 4
    slli    a1, a1, 4
3:  srli    t0, a1, 30
    bnez    t0, 4f
    addi    a4, a4, 2
    slli    a1, a1, 2
4:  srli    t0, a1, 31
    sub     a4, a4, t0          # c = clz(d)
    sll     a6, t3, a4          # dd = d << c, in step B's register
    mv      a1, a0              # r = n
    li      a0, 0               # q
    # c = 1 - t0 + (16, 8, 4, 2 added): t0 = 1 means c even, c + 1 odd
    bnez    t0, 7f              # odd number of steps: start at step B
    mv      a5, a6              # start at step A: dd in a5
5:  # step A: dd in a5, next dd into a6
    srli    a6, a5, 1
    slli    a0, a0, 1           # q <<= 1
    bltu    a1, a5, 7f          # r < dd: q bit = 0
    sub     a1, a1, a5          # r -= dd
    addi    a0, a0, 1           # q bit = 1
7:  # step B: dd in a6, next dd into a5
    srli    a5, a6, 1
    slli    a0, a0, 1
    bltu    a1, a6, 8f
    sub     a1, a1, a6
    addi    a0, a0, 1
8:  bgeu    a5, t3, 5b          # dd >= d: more steps
    ret
    .size quiz_udivmod, .-quiz_udivmod

    .globl quiz_isqrt
    .type quiz_isqrt, @function
quiz_isqrt:                     # a0 = floor(sqrt(x)), a1 = x - a0 * a0
    mv      a1, a0              # x (becomes the remainder)
    li      a0, 0               # y
    lui     a5, 0x40000         # m = 2^30
1:  # step 1: m in a5
    add     a2, a0, a5          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a6, a5, 2           # m of step 2, into a6
    bltu    a1, a2, 2f          # x < b: bit is 0
    add     a0, a0, a5          # y += m
    sub     a1, a1, a2          # x -= b
2:  # step 2: m in a6
    add     a2, a0, a6
    srli    a0, a0, 1
    srli    a5, a6, 2           # m of the next round, back into a5
    bltu    a1, a2, 3f
    add     a0, a0, a6
    sub     a1, a1, a2
3:  bnez    a5, 1b              # 16 steps = 8 rounds
    ret
    .size quiz_isqrt, .-quiz_isqrt

    .globl quiz_smin
    .type quiz_smin, @function
quiz_smin:                      # a0 = the smaller of a0 and a1 (signed)
    blt     a0, a1, 1f          # a0 < a1: a0 is already the answer
    mv      a0, a1
1:  ret
    .size quiz_smin, .-quiz_smin

    .globl quiz_clz5
    .type quiz_clz5, @function
quiz_clz5:                      # a0 = the leading zeros of a0 (a0 != 0)
    li      a1, 0
    srli    t0, a0, 16          # top 16 bits zero?
    bnez    t0, 1f
    addi    a1, a1, 16
    slli    a0, a0, 16
1:  srli    t0, a0, 24          # top 8
    bnez    t0, 2f
    addi    a1, a1, 8
    slli    a0, a0, 8
2:  srli    t0, a0, 28          # top 4
    bnez    t0, 3f
    addi    a1, a1, 4
    slli    a0, a0, 4
3:  srli    t0, a0, 30          # top 2
    bnez    t0, 4f
    addi    a1, a1, 2
    slli    a0, a0, 2
4:  srli    t0, a0, 31          # top 1
    bnez    t0, 5f
    addi    a1, a1, 1
5:  mv      a0, a1
    ret
    .size quiz_clz5, .-quiz_clz5
