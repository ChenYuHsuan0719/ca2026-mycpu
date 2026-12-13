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
    add t0, x0, x0  # result
1:
    andi t1, a1, 1
    beqz t1, 2f
    add t0, t0, a0

2:
    srli a1, a1, 1
    slli a0, a0, 1
    bnez a1, 1b

    mv a0, t0
    ret
    .size quiz_mulu, .-quiz_mulu

    .globl quiz_qmul15
    .type quiz_qmul15, @function
quiz_qmul15:                    # a0 = a * b in Q15, rounded, a tie away from zero
    srai t0, a0, 31  # mask of a0 (if a0 is positive, t0 is all 0)
    srai t1, a1, 31  # mask of a1 (if a1 is negative, t1 is all 1)
    xor t2, a0, t0
    sub t2, t2, t0  # |a0|
    xor t3, a1, t1
    sub t3, t3, t1  # |a1|
    xor t4, t0, t1
    # |a0| * |a1|
    mv t5, x0  # result
1:
    andi t0, t3, 1
    beqz t0, 2f
    add t5, t5, t2

2:
    srli t3, t3, 1
    slli t2, t2, 1
    bnez t3, 1b

    # add 2^14
    li t1, 0x4000
    add t5, t5, t1
    # shift right 15 bits
    srli t5, t5, 15
    # add sign : (t5 ^ t4) − t4
    xor t5, t5, t4
    sub a0, t5, t4
    ret
    .size quiz_qmul15, .-quiz_qmul15

    .globl quiz_udivmod
    .type quiz_udivmod, @function
quiz_udivmod:                   # a0 = n / d, a1 = n % d (unsigned, d != 0)
    mv t0, x0  # quotient
    mv t1, x0  # remainder
    li t2, 32  # counter
    # Edge case : When d > 2 ^ 31
    bgez a1, 1f
    bgeu a0, a1, 3f
    mv a1, a0
    li a0, 0
    ret

1:
    slli t1, t1, 1
    srli t3, a0, 31
    add t1, t1, t3
    slli a0, a0, 1
    slli t0, t0, 1

    bltu t1, a1, 2f
    sub t1, t1, a1
    addi t0, t0, 1
2:
    addi t2, t2, -1
    bnez t2, 1b

    mv a0, t0
    mv a1, t1
    ret

3:
    sub a1, a0, a1
    li a0, 1
    ret
    .size quiz_udivmod, .-quiz_udivmod

    .globl quiz_isqrt
    .type quiz_isqrt, @function
quiz_isqrt:                     # a0 = floor(sqrt(x)), a1 = x - a0 * a0
    mv t0, x0  # result
    li t1, 0x40000000 # try bit

1:
    beqz t1, 2f
    add t2, t0, t1
    bltu a0, t2, 3f
    sub a0, a0, t2
    srli t0, t0, 1
    add t0, t0, t1
    j 4f

3:
    srli t0, t0, 1

4:
    srli t1, t1, 2
    j 1b

2:
    mv a1, a0
    mv a0, t0

    ret
    .size quiz_isqrt, .-quiz_isqrt

    .globl quiz_smin
    .type quiz_smin, @function
quiz_smin:                      # a0 = the smaller of a0 and a1 (signed)
    slt t0, a0, a1
    sub t0, x0, t0  # mask : 0 - (t0  result)
    # a1 ^ ((a0 ^ a1) & mask)
    # mask all 1, means a0 < a1, get a0
    # mask all 0, means a1 < a0, get a1
    # (a0 ^ a1) & all 1 = a0 ^ a1, a1 ^ (a0 ^ a1) = a0
    # (a0 ^ a1) & all 0 = 0, a1 ^ 0 = a1
    xor a0, a0, a1
    and a0, a0, t0
    xor a0, a0, a1
    ret
    .size quiz_smin, .-quiz_smin

# clz5: count the leading zeros of a0 (a0 != 0) with a binary search
# in five steps, k = 16, 8, 4, 2, 1, and no branch.
#
# Each step asks whether the top k bits of v are all zero:
#   1. take the top k bits: shift v right by 32 - k
#   2. turn "all zero" into 1, otherwise 0 (seqz)
#   3. turn that 1 or 0 into s = k or 0: shift left by log2(k)
#   4. shift v left by s, so the next step looks at the bits
#      right below the zeros already counted
#   5. add s to the count
# The first step sets the count to s instead of adding to it.
#
# After the k = 2 step, the leading 1 is in the top two bits, so the
# last step only checks bit 31: one more zero if it is 0. v is not
# shifted again, as no step follows.
#
# The count is returned in a0. With no branch, every call runs the
# same instructions, so a pipeline never flushes after a taken branch.
    .globl quiz_clz5
    .type quiz_clz5, @function
quiz_clz5:                      # a0 = the leading zeros of a0 (a0 != 0)
    # binary search
    # start with 16
    srli t0, a0, 16
    seqz t1, t0  # If t0 = 0, t1 = 1
    slli t1, t1, 4
    sll a0, a0, t1
    mv t4, t1
    # 8
    srli t0, a0, 24
    seqz t1, t0
    slli t1, t1, 3
    sll a0, a0, t1
    add t4, t4, t1
    # 4
    srli t0, a0, 28
    seqz t1, t0
    slli t1, t1, 2
    sll a0, a0, t1
    add t4, t4, t1
    # 2
    srli t0, a0, 30
    seqz t1, t0
    slli t1, t1, 1
    sll a0, a0, t1
    add t4, t4, t1
    # 1
    srli t0, a0, 31
    seqz t1, t0
    add t4, t4, t1

    mv a0, t4
    ret
    .size quiz_clz5, .-quiz_clz5
