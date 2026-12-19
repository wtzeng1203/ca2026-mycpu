// SPDX-License-Identifier: MIT
// quiz-enc: write the instruction builders of Problem A of the quiz here, in RV32I
// assembly. The contracts are in quiz-enc.h; the checks in main.c say what each
// routine must return, and `make -C <task> quiz` prints what it costs.
//
// Rules: base RV32I only (no M, no CSR, no ecall: scripts/quiz-check.py reads this
// object file); the arguments are in a0, a1, ... and the word comes back in a0; s0 to
// s11 and sp must come back as they were; a routine may call another one of this file.
// Every routine below returns zero, so every check fails until you replace it.

    .text

    .globl quiz_mk_i
    .type quiz_mk_i, @function
quiz_mk_i:                      # a0 = opcode, a1 = funct3, a2 = rd, a3 = rs1, a4 = imm (12 bits)
    slli    a4, a4, 20          # imm[11:0] -> w[31:20]; the bits above 11 fall off the top
    slli    a3, a3, 15          # rs1 -> w[19:15]
    slli    a1, a1, 12          # funct3 -> w[14:12]
    or      a4, a4, a0          # | opcode (w[6:0])
    slli    a2, a2, 7           # rd -> w[11:7]
    or      a3, a3, a1          # rs1 | funct3
    or      a4, a4, a2
    or      a0, a4, a3
    ret
    .size quiz_mk_i, .-quiz_mk_i

    .globl quiz_mk_s
    .type quiz_mk_s, @function
quiz_mk_s:                      # a0 = funct3, a1 = rs1, a2 = rs2, a3 = imm (-2048 to 2047)
    andi    t0, a3, 31          # imm[4:0]
    andi    a3, a3, -32         # imm with bits 4:0 cleared: imm[11:5] stays at 11:5
    slli    a1, a1, 15          # rs1 -> w[19:15]
    slli    a0, a0, 12          # funct3 -> w[14:12]
    or      a3, a3, a2          # imm[11:5] at 11:5, rs2 at 4:0 (the low 5 bits are free)
    slli    t0, t0, 7           # imm[4:0] -> w[11:7]
    ori     a0, a0, 0x23        # | opcode STORE
    slli    a3, a3, 20          # one shift places both: imm[11:5] -> w[31:25], rs2 -> w[24:20]
    or      a0, a0, a1
    or      t0, t0, a3
    or      a0, a0, t0
    ret
    .size quiz_mk_s, .-quiz_mk_s

    .globl quiz_mk_b
    .type quiz_mk_b, @function
quiz_mk_b:                      # a0 = funct3, a1 = rs1, a2 = rs2, a3 = off (even, -4096 to 4094)
    srai    t0, a3, 11          # bit 0 = off[11], bits 31:1 = off[12] (off fits in 13 bits)
    andi    t1, a3, 30          # off[4:1] at 4:1 (off[0] is 0)
    andi    t2, a3, 0x7E0       # off[10:5] at 10:5
    andi    t3, t0, 1           # off[11] at bit 0
    andi    t0, t0, -2048       # off[12] at bit 11 (bits 31:11 = sign; the shift drops 31:12)
    or      t2, t2, a2          # | rs2 at 4:0
    or      t1, t1, t3          # {off[4:1], off[11]}: the 5-bit field of w[11:7]
    slli    a1, a1, 15          # rs1 -> w[19:15]
    or      t2, t2, t0          # {off[12], off[10:5], rs2}: the 12 bits of w[31:20]
    slli    a0, a0, 12          # funct3 -> w[14:12]
    slli    t1, t1, 7           # -> w[11:7]
    slli    t2, t2, 20          # -> w[31:20]
    ori     a0, a0, 0x63        # | opcode BRANCH
    or      t1, t1, t2
    or      a0, a0, a1
    or      a0, a0, t1
    ret
    .size quiz_mk_b, .-quiz_mk_b

    .globl quiz_mk_j
    .type quiz_mk_j, @function
quiz_mk_j:                      # a0 = rd, a1 = off (even, -1048576 to 1048574)
    srai    t0, a1, 11          # bit 0 = off[11], bits 8:1 = off[19:12], bits 31:9 = off[20]
    andi    t1, a1, 0x7FE       # off[10:1] at 10:1
    slli    a0, a0, 7           # rd -> w[11:7]
    andi    t2, t0, -2047       # mask 0xFFFFF801: off[11] at bit 0, off[20] at bits 31:11
    andi    t0, t0, 0x1FE       # off[19:12] at 8:1
    ori     a0, a0, 0x6F        # | opcode JAL
    or      t1, t1, t2          # {off[20], off[10:1], off[11]}: the 12 bits of w[31:20]
    slli    t0, t0, 11          # off[19:12] -> w[19:12], where it already is in off
    slli    t1, t1, 20          # -> w[31:20]; the sign bits above bit 11 fall off
    or      a0, a0, t0
    or      a0, a0, t1
    ret
    .size quiz_mk_j, .-quiz_mk_j

    .globl quiz_mk_u
    .type quiz_mk_u, @function
quiz_mk_u:                      # a0 = opcode (lui 0x37, auipc 0x17), a1 = rd, a2 = imm20
    slli    a2, a2, 12          # imm20 -> w[31:12]
    slli    a1, a1, 7           # rd -> w[11:7]
    or      a0, a0, a2
    or      a0, a0, a1
    ret
    .size quiz_mk_u, .-quiz_mk_u
