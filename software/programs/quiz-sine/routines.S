// SPDX-License-Identifier: MIT
// quiz-sine: write the routines of Problem D of the quiz here, in RV32I
// assembly. The contracts are in quiz-sine.h; the checks in main.c say what each
// routine must compute, and `make -C <task> quiz` prints what it costs.
//
// Rules: base RV32I only (no M, no CSR, no ecall: scripts/quiz-check.py reads this
// object file); a0 and a1 carry the arguments and the results; s0 to s11 and sp
// must come back as they were; a routine may call another one of this file.
// The harness gives no table: the coefficients A, B and C of quiz_sinq are yours
// to derive and to place (quiz-sine.h says how), and so is Q = 1024.
// Every routine below returns zeros, so every check fails until you replace it.

    .text

    .globl quiz_f32_to_bf16
    .type quiz_f32_to_bf16, @function
quiz_f32_to_bf16:               # a0 = the BF16 pattern of the binary32 pattern a0 (no NaN)
    srli    t0, a0, 16
    andi    t0, t0, 1           # lowest bit of the kept half (bit 16 of u)
    li      t1, 0x7FFF          # too big for addi: li expands to lui + addi
    add     a0, a0, t1
    add     a0, a0, t0          # u + 0x7FFF + bit: a carry into the exponent is fine
    srli    a0, a0, 16          # drop the low half; the top 16 bits become zero
    ret
    .size quiz_f32_to_bf16, .-quiz_f32_to_bf16

    .globl quiz_fold
    .type quiz_fold, @function
quiz_fold:                      # a0 = r (0 to Q), a1 = 1 when the sine of the angle a0 is negative
    srli    a1, a0, 11
    andi    a1, a1, 1           # neg = bit 11 (the half-turn bit); read before a0 changes
    andi    a0, a0, 0x7FF       # p = angle mod 2Q (low 11 bits; negatives work too)
    li      t0, 1024            # Q
    bgeu    t0, a0, 1f          # p <= Q: r = p
    li      t1, 2048            # 2Q: too big for addi, li expands to lui + addi
    sub     a0, t1, a0          # p > Q: r = 2Q - p (mirror)
1:  ret
    .size quiz_fold, .-quiz_fold

    .globl quiz_mulq15
    .type quiz_mulq15, @function
quiz_mulq15:                    # a0 = (a0 * a1) >> 15, unsigned, the product below 2^32
    bgeu    a0, a1, 1f          # make a1 the smaller one: fewer rounds
    mv      t0, a0
    mv      a0, a1
    mv      a1, t0
1:  li      a2, 0               # p
    beqz    a1, 4f              # y == 0: p = 0
2:  andi    t0, a1, 1           # bit 0
    beqz    t0, 3f
    add     a2, a2, a0
3:  andi    t0, a1, 2           # bit 1 (a1 shifts once per round)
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
4:  srli    a0, a2, 15          # floor(p / 2^15)
    ret
    .size quiz_mulq15, .-quiz_mulq15

    .globl quiz_sinq
    .type quiz_sinq, @function
quiz_sinq:                      # a0 = P(x / Q) in Q15, x = a0 from 0 to Q
    addi    sp, sp, -16         # frame: 16-byte aligned
    sw      ra, 12(sp)          # jal overwrites ra
    sw      s0, 8(sp)           # s0, s1 are callee-saved: keep the caller's
    sw      s1, 4(sp)
    slli    s0, a0, 5           # u = x * 2^15 / Q = x << 5
    mv      a0, s0
    mv      a1, s0
    jal     ra, quiz_mulq15
    mv      s1, a0              # u2 = (u * u) >> 15
    li      a0, 2269            # C (> 2047: li)
    mv      a1, s1
    jal     ra, quiz_mulq15     # (C * u2) >> 15
    li      t0, 20922           # B
    sub     a1, t0, a0          # t = B - ...
    mv      a0, s1
    jal     ra, quiz_mulq15     # (u2 * t) >> 15
    li      t0, 51421           # A
    sub     a1, t0, a0          # t = A - ...
    mv      a0, s0
    jal     ra, quiz_mulq15     # p = (u * t) >> 15
    lw      s1, 4(sp)
    lw      s0, 8(sp)
    lw      ra, 12(sp)
    addi    sp, sp, 16
    ret
    .size quiz_sinq, .-quiz_sinq
