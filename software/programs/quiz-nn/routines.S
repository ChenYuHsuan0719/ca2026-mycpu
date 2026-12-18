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
    # 1197 = 3 * 3 * 7 * 19 = 9 * 133
    # p * 1197 = p * (9 * 133) = (p * 9) * 133
    #          = [p * ((2 ^ 3) + 1)] * ((2 ^ 7) + 5) = t0 * ((2 ^ 7) + 5)
    #          = t0 * (2 ^ 7) + t0 * 5 = t0 * (2 ^ 7) + t0 * ((2 ^ 2) + 1)
    #          = t0 * (2 ^ 7) + t0 * (2 ^ 2) + t0
    slli t0, a0, 3
    add t0, t0, a0
    slli t1, t0, 7
    slli t2, t0, 2
    add t1, t1, t2
    add t1, t1, t0

    add a0, t1, a1
    ret
    .size quiz_rank, .-quiz_rank

    .globl quiz_slot
    .type quiz_slot, @function
quiz_slot:                      # a0 = quiz_states + 130 * i, i = a0
    # 130 = 128 + 2
    # 130 * i = (i << 7) + (i << 1)
    lui  t0, %hi(quiz_states)

    slli t1, a0, 7  # (i << 7)
    slli t2, a0, 1  # (i << 1)
    add t1, t1, t2  # 130 * i

    add t1, t1, t0  # t1 = 130 * i + t0 (hi)
    addi a0, t1, %lo(quiz_states)
    ret
    .size quiz_slot, .-quiz_slot

    .globl quiz_state_copy
    .type quiz_state_copy, @function
quiz_state_copy:                # element dst = element src, dst = a0, src = a1 (even)
    lui  t0, %hi(quiz_states)
    slli t1, a0, 7  # (dst << 7)
    slli t2, a0, 1  # (dst << 1)
    add t1, t1, t2  # 130 * dst
    add t1, t1, t0  # t1 = 130 * dst + t0 (hi)
    addi t1, t1, %lo(quiz_states)  # dst address = quiz_states + 130 × dst

    slli t2, a1, 7  # (src << 7)
    slli t3, a1, 1  # (src << 1)
    add t2, t3, t2  # 130 * src
    add t2, t2, t0  # t2 = 130 * src + t0 (hi)
    addi t2, t2, %lo(quiz_states)  # src address = quiz_states + 130 × src

    addi t0, t1, 128  # The finish address of dst
    addi t3, t2, 128  # The finish address of src

1:
    lw t4, 0(t2)  # get value of src
    sw t4, 0(t1)# Store value to dst
    addi t1, t1, 4  # dst + 4
    addi t2, t2, 4  # src + 4

    bne t1, t0, 1b

    lhu t4, 0(t2)
    sh t4, 0(t1)

    ret
    .size quiz_state_copy, .-quiz_state_copy

    .globl quiz_mul16
    .type quiz_mul16, @function
quiz_mul16:                     # a0 = a * b, a = a0, b = a1 from -4096 to 4096

    srai t0, a1, 31  # b' s mask : b(+/-) : mask(all 0/all 1)
    xor t1, a1, t0  # (b ^ m)
    sub t1, t1, t0  # (b ^ m) - m  #
    xor t2, a0, t0
    sub t2, t2, t0

    add t0, x0, x0  # result
    # Shift and add loop
1:
    andi t3, t1, 1
    beqz t3, 2f
    add t0, t0, t2

2:
    srli t1, t1, 1
    slli t2, t2, 1
    bnez t1, 1b

    mv a0, t0
    ret
    .size quiz_mul16, .-quiz_mul16

    .globl quiz_net
    .type quiz_net, @function
quiz_net:                       # a0 = the sine of u in Q4.12, u = a0, tables at a1

    addi a2, a1, 50  # The start address of TAB
    addi a3, a1, 16  #

    lh a4, 48(a1)
    slli a4, a4, 12

.Lloop_start:
    # loop
    lh a6, 0(a1)  # W[j]
    mv a7, a0  # u
    jal t6, .Lnet_mul
    srai t0, t0, 12
    lh t3, 16(a1)
    add t5, t0, t3

    li t3, 16384
    add t3, t3, t5  # t3 = t
    bge t3, x0, .Lgreater_than_0
    # t smaller than 0
    mv t3, x0

.Lgreater_than_0:
    # check another thing : if t greater than
    li t4, 32767
    ble t3, t4, .Lt_is_between_0_and_32767
    # t greater than 32767
    li t3, 32767

.Lt_is_between_0_and_32767:
    srli t4, t3, 10  # i = t >> 10
    andi t5, t3, 1023  # f = t & 1023

    slli t3, t4, 1
    add t3, a2, t3  # TAB[i] address
    lh t4, 2(t3)  # t4 = TAB[i+1]
    lh t3, 0(t3)  # t3 = TAB[i]
    sub a6, t4, t3
    mv a7, t5
    jal t6, .Lnet_mul
    srai t0, t0, 10

    add a7, t3, t0
    lh a6, 32(a1)  # V[j]
    jal t6, .Lnet_mul
    add a4, a4, t0

    addi a1, a1, 2
    bne a1, a3, .Lloop_start

    srai a0, a4, 12
    ret

.Lnet_mul:

    srai t1, a7, 31  # mask
    xor a7, a7, t1
    sub a7, a7, t1  # a7 convert
    xor a6, a6, t1
    sub a6, a6, t1  # a6 convert

    add t0, x0, x0

8:
    andi t2, a7, 1
    beqz t2, 9f
    add t0, t0, a6

9:
    srli a7, a7, 1
    slli a6, a6, 1
    bnez a7, 8b

    jr t6
    .size quiz_net, .-quiz_net

    .globl quiz_dfs
    .type quiz_dfs, @function
quiz_dfs:                       # a0 = sum over m = n..0 of (x ^ m), n = a0, x = a1
    beqz a0, 1f  # if n==0, return x directly
    # Stack
    addi sp, sp, -16
    sw ra, 8(sp)

    xor t0, a0, a1  # (x ^ n)
    sw t0, 12(sp)

    addi a0, a0, -1  # n - 1
    call quiz_dfs  # The line beyond this line, will execute lots of time

    # Then the result will store in a0
    lw t0, 12(sp)  # t0 = (x ^ n)
    add a0, t0, a0  # a0 = a0 + t0

    lw ra, 8(sp)
    addi sp, sp, 16
    ret

1:
    mv a0, a1
    ret
    .size quiz_dfs, .-quiz_dfs
