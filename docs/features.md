# Features of the original prototype

All values are for the default `sim` build of Voom. Paths are relative to the Voom source tree.

## Instruction set

| Feature | Value | Source |
|---|---|---|
| ISA string | `rv32ima` | `sim/boot/native32.dts:24` |
| Extensions | `i`, `m`, `a`, `zicsr`, `zifencei`, `zicntr` | `sim/boot/native32.dts:26` |
| Virtual memory | Sv32 | `sim/boot/native32.dts:27` |

## Memory map

| Region | Base | Size | Source |
|---|---|---|---|
| RAM | `0x00000000` | 512 MiB | `sim/boot/native32.dts:40` |
| PLIC | `0xf4000000` | 4 MiB | `sim/boot/native32.dts:57` |
| CLINT | `0xff000000` | 64 KiB | `sim/boot/native32.dts:51` |
| Device-tree ROM | `0xfffe0000` | 64 KiB | `rtl/peripherals/rv32_mmio_decode.sv:15` |
| UART | `0xffffc000` | 64 bytes | `sim/boot/native32.dts:67` |

## Timer

| Feature | Value | Source |
|---|---|---|
| Counter | 64-bit, in the CLINT | `rtl/peripherals/timer.sv:47` |
| Timebase | 3.125 MHz | `sim/boot/native32.dts:18` |
| CPU interrupts | Machine software (3), machine timer (7) | `sim/boot/native32.dts:52` |

## Interrupt controller

| Feature | Value | Source |
|---|---|---|
| Controller | PLIC with 15 sources | `sim/boot/native32.dts:61` |
| CPU interrupts | Machine external (11), supervisor external (9) | `sim/boot/native32.dts:62` |
| UART source | 2 | `sim/boot/native32.dts:73` |

## Control and status registers

The decoder raises an illegal-instruction exception for any CSR that is not in its list, so the list below follows the decoder.

| Group | CSRs | Source |
|---|---|---|
| User counters | `cycle`, `time`, `instret`, `hpmcounter3` to `hpmcounter31`, and their upper halves | `rtl/frontend/decode.sv:676`, `rtl/frontend/decode.sv:761` |
| Supervisor setup | `sstatus`, `sie`, `stvec`, `scounteren` | `rtl/frontend/decode.sv:693` |
| Supervisor traps | `sscratch`, `sepc`, `scause`, `stval`, `sip` | `rtl/frontend/decode.sv:699` |
| Supervisor translation | `satp` | `rtl/frontend/decode.sv:778` |
| Machine information | `mvendorid`, `marchid`, `mimpid`, `mhartid` | `rtl/frontend/decode.sv:753` |
| Machine setup | `mstatus`, `mstatush`, `misa`, `medeleg`, `mideleg`, `mie`, `mtvec`, `mcounteren` | `rtl/frontend/decode.sv:714`, `rtl/frontend/decode.sv:769` |
| Machine traps | `mscratch`, `mepc`, `mcause`, `mtval`, `mip` | `rtl/frontend/decode.sv:729` |
| Machine counters | `mcycle`, `minstret`, `mhpmcounter3` to `mhpmcounter31`, and their upper halves | `rtl/frontend/decode.sv:684`, `rtl/frontend/decode.sv:770` |
| Counter control | `mcountinhibit`, `mhpmevent3` to `mhpmevent31` | `rtl/frontend/decode.sv:723` |
| Memory protection | `pmpcfg0` to `pmpcfg3`, `pmpaddr0` to `pmpaddr15`, `mseccfg` | `rtl/frontend/decode.sv:742` |
| CLIC | `0x107`, `0x145`, `0x146`, `0x148` to `0x14b`, `0x307`, `0x345`, `0x346`, `0x348` to `0x34b` | `rtl/frontend/decode.sv:697`, `rtl/frontend/decode.sv:705`, `rtl/frontend/decode.sv:721`, `rtl/frontend/decode.sv:735` |
| Simulator control | `0x8f0` to `0x8f4` (print, fail, finish) | `rtl/frontend/decode.sv:746` |
| Voom-specific | `0x480`, `0xbf8` to `0xbfa`, `0xfc0` (CLINT base), `0xfc1` (PLIC base) | `rtl/frontend/decode.sv:758`, `rtl/frontend/decode.sv:812` |
