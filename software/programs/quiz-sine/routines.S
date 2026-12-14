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
    srli t0, a0, 16
    andi t0, t0, 1
    li t1, 0X7FFF
    add t1, a0, t1
    add t1, t1, t0
    srli a0, t1, 16
    ret
    .size quiz_f32_to_bf16, .-quiz_f32_to_bf16

    .globl quiz_fold
    .type quiz_fold, @function
quiz_fold:                      # a0 = r (0 to Q), a1 = 1 when the sine of the angle a0 is negative
    srli t0, a0, 11
    andi t0, t0, 1  # get bit 11
    andi t1, a0, 0x7FF  # get lower 11 bits = p
    addi t2, x0, 1024
    ble t1, t2, 1f
    li t2, 2048
    sub a0, t2, t1  # a0 = r = 2048 − p
    mv a1, t0  # neg = t0
    ret

1:
    mv a0, t1  # r = p = a0
    mv a1, t0  # neg = t0
    ret
    .size quiz_fold, .-quiz_fold

    .globl quiz_mulq15
    .type quiz_mulq15, @function
quiz_mulq15:                    # a0 = (a0 * a1) >> 15, unsigned, the product below 2^32
    add t0, x0, x0  # result

1:
    andi t1, a1, 1
    beqz t1, 2f
    add t0, t0, a0

2:
    srli a1, a1, 1
    slli a0, a0, 1
    bnez a1, 1b

    srli a0, t0, 15
    ret
    .size quiz_mulq15, .-quiz_mulq15

    .globl quiz_sinq
    .type quiz_sinq, @function
quiz_sinq:                      # a0 = P(x / Q) in Q15, x = a0 from 0 to Q
    addi sp, sp, -16     # open 16 bytes space
    sw   ra, 12(sp)      # save ra in

    slli t0, a0, 5  # u = x

    sw t0, 8(sp)

    # Place the first argument in `a0` and the second in `a1` (using `mv` or `lw`).
    # Call `quiz_mulq15`.
    # The result is in `a0`.
    mv a0, t0
    mv a1, t0
    call quiz_mulq15  # u * u
    sw a0, 0(sp)  # a0 = u * u

    li a0, 2269  # C
    lw a1, 0(sp)
    call quiz_mulq15  # mulq15(C, u2)
    li t2, 20922  # B
    sub a1, t2, a0 # t  = B − mulq15(C, u2)

    lw a0, 0(sp)  # u2
    call quiz_mulq15  # mulq15(u2, t)
    li t2, 51421
    sub a1, t2, a0  # t  = A − mulq15(u2, t)

    lw a0, 8(sp)  # u
    call quiz_mulq15  # p  = mulq15(u, t)

    lw ra, 12(sp)
    addi sp, sp, 16

    ret
    .size quiz_sinq, .-quiz_sinq
