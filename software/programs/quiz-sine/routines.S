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
    lui     t1, 8               # 0x8000: no inputs, start first
    addi    t2, a0, -1          # u - 1; with 0x8000 this makes u + 0x7FFF
    srli    t0, a0, 16
    add     t2, t2, t1          # chain 1: u + 0x7FFF
    andi    t0, t0, 1           # chain 2: bit 16 of u (lowest kept bit)
    add     t2, t2, t0          # u + 0x7FFF + bit: a carry into the exponent is fine
    srli    a0, t2, 16          # drop the low half; the top 16 bits become zero
    ret
    .size quiz_f32_to_bf16, .-quiz_f32_to_bf16

    .globl quiz_fold
    .type quiz_fold, @function
quiz_fold:                      # a0 = r (0 to Q), a1 = 1 when the sine of the angle a0 is negative
    slli    t0, a0, 21          # bit 10 (p >= Q: mirror) to bit 31
    srli    a1, a0, 11
    srai    t0, t0, 31          # m = -1 to mirror, 0 to keep
    andi    a1, a1, 1           # neg = bit 11 (the half-turn bit)
    xor     a0, a0, t0
    sub     a0, a0, t0          # angle or -angle: (x ^ m) - m
    andi    a0, a0, 0x7FF       # mod 2Q: p, or 2Q - p = -p mod 2Q
    ret
    .size quiz_fold, .-quiz_fold

    .globl quiz_mulq15
    .type quiz_mulq15, @function
quiz_mulq15:                    # a0 = (a0 * a1) >> 15, unsigned, the product below 2^32
    bgeu    a0, a1, 1f          # make a1 the smaller one: fewer rounds
    mv      t0, a0
    mv      a0, a1
    mv      a1, t0
1:  li      a2, 0               # p (no a1 == 0 check: the loop handles it)
2:  andi    t0, a1, 1           # test all 4 bits first: each beqz is
    andi    t2, a1, 2           # 4 instructions after its andi (no Stall wait)
    andi    t3, a1, 4
    andi    t4, a1, 8
    srli    a1, a1, 4           # next 4 bits, far from the bnez below
    beqz    t0, 10f
    add     a2, a2, a0          # bit 0: + a
10: beqz    t2, 11f
    slli    t1, a0, 1           # shift only when the bit is 1
    add     a2, a2, t1          # bit 1: + 2a
11: beqz    t3, 12f
    slli    t1, a0, 2
    add     a2, a2, t1          # bit 2: + 4a
12: beqz    t4, 13f
    slli    t1, a0, 3
    add     a2, a2, t1          # bit 3: + 8a
13: slli    a0, a0, 4           # next weight
    bnez    a1, 2b
    srli    a0, a2, 15          # floor(p / 2^15)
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
