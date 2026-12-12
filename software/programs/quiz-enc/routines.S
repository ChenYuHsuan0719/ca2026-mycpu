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
    slli a1, a1, 12
    slli a2, a2, 7
    slli a3, a3, 15
    slli a4, a4, 20
    or a0, a0, a1
    or a0, a0, a2
    or a0, a0, a3
    or a0, a0, a4
    ret
    .size quiz_mk_i, .-quiz_mk_i

    .globl quiz_mk_s
    .type quiz_mk_s, @function
quiz_mk_s:                      # a0 = funct3, a1 = rs1, a2 = rs2, a3 = imm (-2048 to 2047)
    slli a0, a0, 12
    slli a1, a1, 15
    slli a2, a2, 20
    andi t0, a3, -32  # w[31:25] = imm[11:5]
    slli t0, t0, 20  # Automatically discard bits 12 and above.
    andi a3, a3, 0X0000001F
    slli a3, a3, 7  # w[11:7] = imm[4:0]
    or a0, a0, a1
    or a0, a0, a2
    or a0, a0, t0
    or a0, a0, a3
    ori a0, a0, 0X23
    ret
    .size quiz_mk_s, .-quiz_mk_s

    .globl quiz_mk_b
    .type quiz_mk_b, @function
quiz_mk_b:                      # a0 = funct3, a1 = rs1, a2 = rs2, a3 = off (even, -4096 to 4094)
    slli a0, a0, 12
    slli a1, a1, 15
    slli a2, a2, 20
    andi t0, a3, 0X7E0
    slli t0, t0, 20  # w[30:25] = off[10:5]
    andi t1, a3, 0X1F
    slli t1, t1, 7  # w[11:8] = off[4:1]
    srli t2, a3, 4
    andi t3, t2, 0X100
    slli t3, t3, 23  # w[31] = off[12]
    andi t2, t2, 0X80  # w[7] = off[11]
    or a0, a0, a1
    or a0, a0, a2
    or a0, a0, t0
    or a0, a0, t1
    or a0, a0, t2
    or a0, a0, t3
    ori a0, a0, 0x63
    ret
    .size quiz_mk_b, .-quiz_mk_b

# later optimize_b

    .globl quiz_mk_j
    .type quiz_mk_j, @function
quiz_mk_j:                      # a0 = rd, a1 = off (even, -1048576 to 1048574)
    slli a0, a0, 7
    andi t0, a1, 0X7FE
    slli t0, t0, 20  # w[30:21] = off[10:1]
    li t1, 2048
    and t2, a1, t1
    slli t2, t2, 9  # w[20] = off[11]
    li t1, 1044480
    and t3, a1, t1  # w[19:12] = off[19:12]
    li t1, 1048576
    and t1, a1, t1
    slli t1, t1, 11
    or a0, a0, t0
    or a0, a0, t1
    or a0, a0, t2
    or a0, a0, t3
    ori a0, a0, 0x6F
    ret
    .size quiz_mk_j, .-quiz_mk_j

# later optimize_J


    .globl quiz_mk_u
    .type quiz_mk_u, @function
quiz_mk_u:                      # a0 = opcode (lui 0x37, auipc 0x17), a1 = rd, a2 = imm20
    slli a1, a1, 7
    slli a2, a2, 12
    or a0, a0, a1
    or a0, a0, a2
    ret
    .size quiz_mk_u, .-quiz_mk_u
