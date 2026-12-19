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
    mv      a2, a0              # a2 = multiplicand, a1 = multiplier
    bgeu    a0, a1, 1f          # b already the smaller one: fewer rounds
    mv      a2, a1              # swap: multiply b by a
    mv      a1, a0
1:  li      a0, 0               # r in a0: no move at the end (r = 0 if a1 == 0)
2:  andi    t0, a1, 1           # test all 4 bits first: each beqz is
    andi    t2, a1, 2           # 4 instructions after its andi (no Stall wait)
    andi    t3, a1, 4
    andi    t4, a1, 8
    srli    a1, a1, 4           # next 4 bits, far from the bnez below
    beqz    t0, 10f
    add     a0, a0, a2          # bit 0: + a
10: beqz    t2, 11f
    slli    t1, a2, 1           # shift only when the bit is 1
    add     a0, a0, t1          # bit 1: + 2a
11: beqz    t3, 12f
    slli    t1, a2, 2
    add     a0, a0, t1          # bit 2: + 4a
12: beqz    t4, 13f
    slli    t1, a2, 3
    add     a0, a0, t1          # bit 3: + 8a
13: slli    a2, a2, 4           # next weight
    bnez    a1, 2b
    ret
    .size quiz_mulu, .-quiz_mulu

    .globl quiz_qmul15
    .type quiz_qmul15, @function
quiz_qmul15:                    # a0 = a * b in Q15, rounded, a tie away from zero
    xor     t5, a0, a1          # bit 31 = sign of the result
    srai    t0, a0, 31
    srai    t1, a1, 31
    xor     a0, a0, t0
    xor     a1, a1, t1
    sub     a0, a0, t0          # |a|
    sub     a1, a1, t1          # |b|
    mv      a2, a0              # a2 = multiplicand, a1 = multiplier
    bgeu    a0, a1, 1f          # make the multiplier the smaller |x|
    mv      a2, a1
    mv      a1, a0
1:  lui     a0, 4               # p starts at 2^14: the rounding half, added once
2:  andi    t0, a1, 1           # test all 4 bits first: each beqz is
    andi    t2, a1, 2           # 4 instructions after its andi (no Stall wait)
    andi    t3, a1, 4
    andi    t4, a1, 8
    srli    a1, a1, 4           # next 4 bits, far from the bnez below
    beqz    t0, 10f
    add     a0, a0, a2          # bit 0: + a
10: beqz    t2, 11f
    slli    t1, a2, 1           # shift only when the bit is 1
    add     a0, a0, t1          # bit 1: + 2a
11: beqz    t3, 12f
    slli    t1, a2, 2
    add     a0, a0, t1          # bit 2: + 4a
12: beqz    t4, 13f
    slli    t1, a2, 3
    add     a0, a0, t1          # bit 3: + 8a
13: slli    a2, a2, 4           # next weight
    bnez    a1, 2b
    srli    a0, a0, 15          # (p + 2^14) >> 15
    bgez    t5, 8f
    sub     a0, zero, a0        # negative result
8:  ret
    .size quiz_qmul15, .-quiz_qmul15

    .globl quiz_udivmod
    .type quiz_udivmod, @function
quiz_udivmod:                   # a0 = n / d, a1 = n % d (unsigned, d != 0)
    mv      t3, a1              # keep d: dd and the loop end use it
    srli    t0, a1, 16
    srli    t1, a1, 24
    lla     t4, clz5_tab        # the byte table of quiz_clz5 (same file)
    srli    t2, a1, 8
    beqz    t0, 2f              # top half zero: c >= 16
    beqz    t1, 1f
    add     t1, t4, t1          # byte 3 not zero: c = clz8(d >> 24)
    lbu     a4, 0(t1)
    andi    t0, a4, 3           # (c + 1) mod 4 picks the entry: c&3 = 3 A, 2 B, 1 C, 0 D
    sll     a6, t3, a4          # dd = d << c: top bit set, r never overflows
    mv      a1, a0              # r = n
    li      a0, 0               # q
    mv      a5, a6              # dd in both registers: any entry step finds it
    beqz    t0, 23f             # c&3 = 0: start at D
    addi    t0, t0, -2
    beqz    t0, 21f             # c&3 = 2: start at B
    bltz    t0, 22f             # c&3 = 1: start at C
    j       20f                 # c&3 = 3: start at A
1:  add     t0, t4, t0          # byte 2: c = 8 + clz8(d >> 16)
    lbu     a4, 0(t0)
    addi    a4, a4, 8           # c
    andi    t0, a4, 3
    sll     a6, t3, a4
    mv      a1, a0
    li      a0, 0
    mv      a5, a6
    beqz    t0, 23f
    addi    t0, t0, -2
    beqz    t0, 21f
    bltz    t0, 22f
    j       20f
2:  beqz    t2, 3f
    add     t2, t4, t2          # byte 1: c = 16 + clz8(d >> 8)
    lbu     a4, 0(t2)
    addi    a4, a4, 16          # c
    andi    t0, a4, 3
    sll     a6, t3, a4
    mv      a1, a0
    li      a0, 0
    mv      a5, a6
    beqz    t0, 23f
    addi    t0, t0, -2
    beqz    t0, 21f
    bltz    t0, 22f
    j       20f
3:  add     t1, t4, a1          # byte 0: c = 24 + clz8(d)
    lbu     a4, 0(t1)
    addi    a4, a4, 24          # c
    andi    t0, a4, 3
    sll     a6, t3, a4
    mv      a1, a0
    li      a0, 0
    mv      a5, a6
    beqz    t0, 23f
    addi    t0, t0, -2
    beqz    t0, 21f
    bltz    t0, 22f             # c&3 = 3 falls through to A
20: srli    a6, a5, 1           # step A: dd in a5, next dd into a6
    slli    a0, a0, 1           # q <<= 1
    bltu    a1, a5, 21f         # r < dd: q bit = 0
    sub     a1, a1, a5          # r -= dd
    addi    a0, a0, 1           # q bit = 1
21: srli    a5, a6, 1           # step B: dd in a6, next dd into a5
    slli    a0, a0, 1
    bltu    a1, a6, 22f
    sub     a1, a1, a6
    addi    a0, a0, 1
22: srli    a6, a5, 1           # step C: dd in a5
    slli    a0, a0, 1
    bltu    a1, a5, 23f
    sub     a1, a1, a5
    addi    a0, a0, 1
23: srli    a5, a6, 1           # step D: dd in a6
    slli    a0, a0, 1
    bltu    a1, a6, 24f
    sub     a1, a1, a6
    addi    a0, a0, 1
24: bgeu    a5, t3, 20b         # dd >= d: another round of 4 steps
    ret
    .size quiz_udivmod, .-quiz_udivmod

    .globl quiz_isqrt
    .type quiz_isqrt, @function
quiz_isqrt:                     # a0 = floor(sqrt(x)), a1 = x - a0 * a0
    mv      a1, a0              # a1 = x, becomes the remainder
    li      a0, 0               # a0 = y (root so far)
    # Binary search for the first step: the largest j with 4^j <= x.
    # Each test checks x >> 2j != 0 (x >= 4^j); 4 tests pick 1 of 16.
isq_t:
    srli    t0, a1, 16         # x >= 4^8?
    bnez    t0, isq_th
isq_tl:
    srli    t0, a1, 8          # x >= 4^4?
    bnez    t0, isq_tlh
isq_tll:
    srli    t0, a1, 4          # x >= 4^2?
    bnez    t0, isq_tllh
isq_tlll:
    srli    t0, a1, 2          # x >= 4^1?
    bnez    t0, isq_tlllh
isq_tllll:
    j       isq_s0
isq_tlllh:
    j       isq_s1
isq_tllh:
    srli    t0, a1, 6          # x >= 4^3?
    bnez    t0, isq_tllhh
isq_tllhl:
    j       isq_s2
isq_tllhh:
    j       isq_s3
isq_tlh:
    srli    t0, a1, 12         # x >= 4^6?
    bnez    t0, isq_tlhh
isq_tlhl:
    srli    t0, a1, 10         # x >= 4^5?
    bnez    t0, isq_tlhlh
isq_tlhll:
    j       isq_s4
isq_tlhlh:
    j       isq_s5
isq_tlhh:
    srli    t0, a1, 14         # x >= 4^7?
    bnez    t0, isq_tlhhh
isq_tlhhl:
    lui     a6, 1           # m = 4^6
    j       isq_s6
isq_tlhhh:
    lui     a5, 4           # m = 4^7
    j       isq_s7
isq_th:
    srli    t0, a1, 24         # x >= 4^12?
    bnez    t0, isq_thh
isq_thl:
    srli    t0, a1, 20         # x >= 4^10?
    bnez    t0, isq_thlh
isq_thll:
    srli    t0, a1, 18         # x >= 4^9?
    bnez    t0, isq_thllh
isq_thlll:
    lui     a6, 16          # m = 4^8
    j       isq_s8
isq_thllh:
    lui     a5, 64          # m = 4^9
    j       isq_s9
isq_thlh:
    srli    t0, a1, 22         # x >= 4^11?
    bnez    t0, isq_thlhh
isq_thlhl:
    lui     a6, 256         # m = 4^10
    j       isq_s10
isq_thlhh:
    lui     a5, 1024        # m = 4^11
    j       isq_s11
isq_thh:
    srli    t0, a1, 28         # x >= 4^14?
    bnez    t0, isq_thhh
isq_thhl:
    srli    t0, a1, 26         # x >= 4^13?
    bnez    t0, isq_thhlh
isq_thhll:
    lui     a6, 4096        # m = 4^12
    j       isq_s12
isq_thhlh:
    lui     a5, 16384       # m = 4^13
    j       isq_s13
isq_thhh:
    srli    t0, a1, 30         # x >= 4^15?
    bnez    t0, isq_thhhh
isq_thhhl:
    lui     a6, 65536       # m = 4^14
    j       isq_s14
isq_thhhh:
    lui     a5, 262144      # m = 4^15
    j       isq_s15
    # Step j: b = y + m (m = 4^j); y >>= 1; if x >= b: x -= b, y += m.
    # y holds the root so far times 2^(j+1). Steps j >= 6 keep m in a5/a6
    # (alternating) and compute the next m; steps j <= 5 use m as an immediate.
isq_s15:
    add     a2, a0, a5          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a6, a5, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a5          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s14:
    add     a2, a0, a6          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a5, a6, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a6          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s13:
    add     a2, a0, a5          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a6, a5, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a5          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s12:
    add     a2, a0, a6          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a5, a6, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a6          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s11:
    add     a2, a0, a5          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a6, a5, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a5          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s10:
    add     a2, a0, a6          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a5, a6, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a6          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s9:
    add     a2, a0, a5          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a6, a5, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a5          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s8:
    add     a2, a0, a6          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a5, a6, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a6          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s7:
    add     a2, a0, a5          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a6, a5, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a5          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s6:
    add     a2, a0, a6          # b = y + m
    srli    a0, a0, 1           # y >>= 1
    srli    a5, a6, 2          # next m
    bltu    a1, a2, 1f          # x < b: bit is 0
    add     a0, a0, a6          # bit is 1: y += m
    sub     a1, a1, a2          # x -= b
1:
isq_s5:
    addi    a2, a0, 1024        # b = y + m
    srli    a0, a0, 1
    bltu    a1, a2, 1f
    addi    a0, a0, 1024
    sub     a1, a1, a2
1:
isq_s4:
    addi    a2, a0, 256         # b = y + m
    srli    a0, a0, 1
    bltu    a1, a2, 1f
    addi    a0, a0, 256
    sub     a1, a1, a2
1:
isq_s3:
    addi    a2, a0, 64          # b = y + m
    srli    a0, a0, 1
    bltu    a1, a2, 1f
    addi    a0, a0, 64
    sub     a1, a1, a2
1:
isq_s2:
    addi    a2, a0, 16          # b = y + m
    srli    a0, a0, 1
    bltu    a1, a2, 1f
    addi    a0, a0, 16
    sub     a1, a1, a2
1:
isq_s1:
    addi    a2, a0, 4           # b = y + m
    srli    a0, a0, 1
    bltu    a1, a2, 1f
    addi    a0, a0, 4
    sub     a1, a1, a2
1:
isq_s0:
    addi    a2, a0, 1           # b = y + m
    srli    a0, a0, 1
    bltu    a1, a2, 1f
    addi    a0, a0, 1
    sub     a1, a1, a2
1:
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
    srli    t0, a0, 16          # bits 31:16
    srli    t1, a0, 24          # bits 31:24
    lla     t3, clz5_tab        # clz of a byte: clz5_tab[i], i = 0..255
    srli    t2, a0, 8           # bits 31:8
    beqz    t0, 2f              # top half zero: the answer is 16 or more
    beqz    t1, 1f
    add     t1, t3, t1          # byte 3 not zero: clz = clz8(v >> 24)
    lbu     a0, 0(t1)
    ret
1:  add     t0, t3, t0          # byte 2: clz = 8 + clz8(v >> 16)
    lbu     a0, 0(t0)
    addi    a0, a0, 8
    ret
2:  beqz    t2, 3f
    add     t2, t3, t2          # byte 1: clz = 16 + clz8(v >> 8)
    lbu     a0, 0(t2)
    addi    a0, a0, 16
    ret
3:  add     t3, t3, a0          # byte 0: clz = 24 + clz8(v)
    lbu     a0, 0(t3)
    addi    a0, a0, 24
    ret
    .size quiz_clz5, .-quiz_clz5

    .section .rodata
clz5_tab:                       # clz8(i): leading zeros of the byte i (clz8(0) = 8)
    .byte 8, 7, 6, 6, 5, 5, 5, 5, 4, 4, 4, 4, 4, 4, 4, 4
    .byte 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3
    .byte 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2
    .byte 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2
    .byte 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1
    .byte 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1
    .byte 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1
    .byte 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1
    .byte 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
    .byte 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
    .byte 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
    .byte 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
    .byte 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
    .byte 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
    .byte 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
    .byte 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
    .text
