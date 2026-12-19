// SPDX-License-Identifier: MIT
// quiz-nn: write the routines of Problem E of the quiz here, in RV32I assembly.
// The contracts are in quiz-nn.h; the checks in main.c say what each routine
// must compute, and `make -C <task> quiz` prints what it costs.
//
// Rules: base RV32I only (no M, no CSR, no ecall: scripts/quiz-check.py reads this
// object file); a0 and a1 carry the arguments and the results; s0 to s11 and sp
// must come back as they were; a routine may call another one of this file.
// quiz_states (the array of states) is defined by main.c: use
// lui/addi with %hi(quiz_states) and %lo(quiz_states). The tables of the network
// come in through the pointer in a1 of quiz_net.
// Every routine below returns zeros, so every check fails until you replace it.

    .text

    .globl quiz_rank
    .type quiz_rank, @function
quiz_rank:                      # a0 = p * 1197 + o, p = a0, o = a1
    # 1197 = 63 * 19 = (2^6 - 1) * (2 * 9 + 1), 9 = 2^3 + 1: three steps
    slli    t0, a0, 3
    add     t0, t0, a0          # 9p
    slli    t0, t0, 1
    add     t0, t0, a0          # 19p = 2 * 9p + p
    slli    t1, t0, 6
    sub     t0, t1, t0          # 1197p = 64 * 19p - 19p
    add     a0, t0, a1          # + o (mod 2^32: overflow is fine)
    ret
    .size quiz_rank, .-quiz_rank

    .globl quiz_slot
    .type quiz_slot, @function
quiz_slot:                      # a0 = quiz_states + 130 * i, i = a0
    lui     t0, %hi(quiz_states)      # no inputs: start first
    slli    t1, a0, 7           # 128i
    slli    t2, a0, 1           # 2i (own register: a0 stays readable)
    addi    t0, t0, %lo(quiz_states)  # base: 3 instructions after lui
    add     t1, t1, t2          # 130i = 128i + 2i (mod 2^32)
    add     a0, t1, t0          # base + 130i
    ret
    .size quiz_slot, .-quiz_slot

    .globl quiz_state_copy
    .type quiz_state_copy, @function
quiz_state_copy:                # element dst = element src, dst = a0, src = a1 (even)
    # src first: the loads need it; dst is only needed by the first store
    lui     a3, %hi(quiz_states)
    slli    a4, a1, 7           # 128 * src
    slli    a6, a1, 1           # 2 * src (own register: no wait on a1)
    addi    a3, a3, %lo(quiz_states)  # base
    add     a1, a6, a4          # 130 * src
    slli    a5, a0, 7           # 128 * dst (fills the gap before a1 is ready)
    slli    a7, a0, 1           # 2 * dst
    add     a1, a1, a3          # src address
    add     a0, a7, a5          # 130 * dst
    # 32 words (offsets 0..124), 8 loads then 8 stores: no load-use stall
    lw      t0, 0(a1)
    lw      t1, 4(a1)
    add     a0, a0, a3          # dst address, done among the loads
    lw      t2, 8(a1)
    lw      t3, 12(a1)
    lw      t4, 16(a1)
    lw      t5, 20(a1)
    lw      t6, 24(a1)
    lw      a2, 28(a1)
    sw      t0, 0(a0)
    sw      t1, 4(a0)
    sw      t2, 8(a0)
    sw      t3, 12(a0)
    sw      t4, 16(a0)
    sw      t5, 20(a0)
    sw      t6, 24(a0)
    sw      a2, 28(a0)
    lw      t0, 32(a1)
    lw      t1, 36(a1)
    lw      t2, 40(a1)
    lw      t3, 44(a1)
    lw      t4, 48(a1)
    lw      t5, 52(a1)
    lw      t6, 56(a1)
    lw      a2, 60(a1)
    sw      t0, 32(a0)
    sw      t1, 36(a0)
    sw      t2, 40(a0)
    sw      t3, 44(a0)
    sw      t4, 48(a0)
    sw      t5, 52(a0)
    sw      t6, 56(a0)
    sw      a2, 60(a0)
    lw      t0, 64(a1)
    lw      t1, 68(a1)
    lw      t2, 72(a1)
    lw      t3, 76(a1)
    lw      t4, 80(a1)
    lw      t5, 84(a1)
    lw      t6, 88(a1)
    lw      a2, 92(a1)
    sw      t0, 64(a0)
    sw      t1, 68(a0)
    sw      t2, 72(a0)
    sw      t3, 76(a0)
    sw      t4, 80(a0)
    sw      t5, 84(a0)
    sw      t6, 88(a0)
    sw      a2, 92(a0)
    lw      t0, 96(a1)
    lw      t1, 100(a1)
    lw      t2, 104(a1)
    lw      t3, 108(a1)
    lw      t4, 112(a1)
    lw      t5, 116(a1)
    lw      t6, 120(a1)
    lw      a2, 124(a1)
    lhu     a5, 128(a1)         # last 2 bytes: a halfword, no byte access
    sw      t0, 96(a0)
    sw      t1, 100(a0)
    sw      t2, 104(a0)
    sw      t3, 108(a0)
    sw      t4, 112(a0)
    sw      t5, 116(a0)
    sw      t6, 120(a0)
    sw      a2, 124(a0)
    sh      a5, 128(a0)         # a 33rd word would overwrite the next element
    ret
    .size quiz_state_copy, .-quiz_state_copy

    .globl quiz_mul16
    .type quiz_mul16, @function
quiz_mul16:                     # a0 = a * b, a = a0, b = a1 from -4096 to 4096
    bgez    a1, 1f
    sub     a0, zero, a0        # b < 0: a * b = (-a) * (-b)
    sub     a1, zero, a1        # b now 0..4096 (13 bits)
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
4:  mv      a0, a2              # mod 2^32: sign of a needs no care
    ret
    .size quiz_mul16, .-quiz_mul16

    .globl quiz_net
    .type quiz_net, @function
quiz_net:                       # a0 = the sine of u in Q4.12, u = a0, tables at a1
    addi    sp, sp, -32         # ra + s0..s5, 16-byte aligned
    sw      ra, 28(sp)
    sw      s0, 24(sp)
    sw      s1, 20(sp)
    sw      s2, 16(sp)
    sw      s3, 12(sp)
    sw      s4, 8(sp)
    sw      s5, 4(sp)
    mv      s0, a0              # u
    mv      s1, a1              # &W[j]; B[j] at +16, V[j] at +32
    lh      t0, 48(a1)          # B2
    slli    s2, t0, 12          # acc = B2 * 4096
    addi    s3, a1, 16          # loop end: 8 halfwords later
    addi    s4, a1, 50          # &TAB[0]
3:  lh      a0, 0(s1)           # W[j]
    mv      a1, s0              # u (0..4096) as mul16's b
    jal     ra, quiz_mul16
    srai    a0, a0, 12
    lh      t0, 16(s1)          # B[j]
    add     a0, a0, t0          # z = ((W[j] * u) >> 12) + B[j]
    # act(z): t = clamp(z + 16384, 0, 32767)
    li      t0, 16384
    add     a0, a0, t0
    bgez    a0, 1f              # signed compares
    li      a0, 0
1:  li      t0, 32767
    bge     t0, a0, 2f
    mv      a0, t0
2:  srli    t1, a0, 10          # i = t >> 10 (0..31)
    andi    a1, a0, 1023        # f (0..1023) as mul16's b
    slli    t1, t1, 1
    add     t1, t1, s4          # &TAB[i]
    lh      s5, 0(t1)           # TAB[i], kept across the call
    lh      a0, 2(t1)           # TAB[i + 1]
    sub     a0, a0, s5          # diff (up to +-8192: not b)
    jal     ra, quiz_mul16
    srai    a0, a0, 10
    add     a1, a0, s5          # act = TAB[i] + ((diff * f) >> 10), |act| <= 4096
    lh      a0, 32(s1)          # V[j] (full 16 bits: not b)
    jal     ra, quiz_mul16
    add     s2, s2, a0          # acc += V[j] * act
    addi    s1, s1, 2           # j++
    bne     s1, s3, 3b
    srai    a0, s2, 12          # acc >> 12
    lw      s5, 4(sp)
    lw      s4, 8(sp)
    lw      s3, 12(sp)
    lw      s2, 16(sp)
    lw      s1, 20(sp)
    lw      s0, 24(sp)
    lw      ra, 28(sp)
    addi    sp, sp, 32
    ret
    .size quiz_net, .-quiz_net

    .globl quiz_dfs
    .type quiz_dfs, @function
quiz_dfs:                       # a0 = sum over m = n..0 of (x ^ m), n = a0, x = a1
    beqz    a0, 1f              # dfs(0, x) = x: no frame needed
    addi    sp, sp, -16         # one 16-byte frame per level
    xor     t0, a1, a0          # x ^ n: the only value needed after the call
    addi    a0, a0, -1          # n - 1 (a0 read by xor first)
    sw      ra, 4(sp)           # our jal overwrites ra
    sw      t0, 0(sp)           # 0(sp): the frame's lowest word must be written
    jal     ra, quiz_dfs        # a0 = dfs(n - 1, x); a1 = x is never written
    lw      t0, 0(sp)           # x ^ n
    lw      ra, 4(sp)
    addi    sp, sp, 16          # between the loads and their uses
    add     a0, a0, t0          # + dfs(n - 1, x), mod 2^32
    ret
1:  mv      a0, a1
    ret
1:  mv      a0, a1
    ret
    .size quiz_dfs, .-quiz_dfs
