// SPDX-License-Identifier: MIT
// Platform back end for Voom and the out-of-order core that reimplements it.
//   Init:    install the default trap vector and set up the UART.
//   Console: the 16550 UART at 0xffffc000, registers 8 bytes apart.
//   Exit:    a write to CSR 0x8f4 (pass) or 0x8f3 (fail) ends the simulation.
//   Markers: the HINT instructions slti x0, x0, 1 (start) and slti x0, x0, 2
//            (stop), which a core executes as no-ops and the retire log shows.
// The addresses and the CSRs are those of docs/features.md. Linked after the
// program objects, so the program's addresses do not depend on this file.

#include <stdint.h>
#include <stdio.h>

#include "syscalls.h"

#define UART_REG(n) (*(volatile uint8_t *) (0xffffc000u + 8 * (n)))
#define UART_THR UART_REG(0)  // transmit holding register; DLAB=1: divisor low
#define UART_DLM UART_REG(1)  // DLAB=1: divisor high
#define UART_FCR UART_REG(2)  // FIFO control
#define UART_LCR UART_REG(3)  // line control
#define UART_LSR UART_REG(5)  // line status

#define LCR_8N1 0x03
#define LCR_DLAB 0x80
#define FCR_ENABLE_AND_CLEAR 0x07
#define LSR_THRE 0x20  // the transmitter takes another byte

#define STR_(x) #x
#define STR(x) STR_(x)

// Default trap vector, as on MyCPU: a trap that the program has not claimed
// with its own mtvec is fatal, and a trap while reporting exits at once.
__attribute__((used, noreturn)) static void trap_report(unsigned long mcause,
                                                        unsigned long mepc,
                                                        unsigned long mtval)
{
    printf("\ntrap: mcause=0x%08lx mepc=0x%08lx mtval=0x%08lx\n", mcause, mepc,
           mtval);
    platform_exit(EXIT_TRAP);
}

__attribute__((naked, aligned(4))) static void trap_entry(void)
{
    __asm__("    la      t0, trap_nested\n"
            "    csrw    mtvec, t0\n"
            "    la      sp, __stack_top\n"
            "    csrr    a0, mcause\n"
            "    csrr    a1, mepc\n"
            "    csrr    a2, mtval\n"
            "    tail    trap_report\n"
            "    .balign 4\n"
            "trap_nested:\n"
            "    li      a0, " STR(EXIT_TRAP) "\n"
            "    tail    platform_exit\n");
}

void platform_init(void)
{
    __asm__ volatile("csrw mtvec, %0" : : "r"(trap_entry));

    // The divisor 1 is the fastest rate, and the one that Linux uses here.
    UART_LCR = LCR_DLAB | LCR_8N1;
    UART_THR = 1;
    UART_DLM = 0;
    UART_LCR = LCR_8N1;
    UART_FCR = FCR_ENABLE_AND_CLEAR;
}

void platform_putchar(int c)
{
    while (!(UART_LSR & LSR_THRE))
        ;
    UART_THR = (uint8_t) c;
}

void platform_exit(int code)
{
    if (code == 0)
        __asm__ volatile("csrw 0x8f4, %0" : : "r"(code));
    else
        __asm__ volatile("csrw 0x8f3, %0" : : "r"(code));
    for (;;)
        ;
}

void bench_mark_start(void)
{
    __asm__ volatile("slti x0, x0, 1" : : : "memory");
}

void bench_mark_stop(void)
{
    __asm__ volatile("slti x0, x0, 2" : : : "memory");
}
