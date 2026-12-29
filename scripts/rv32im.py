#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Interpret an RV32IM program and write the retire log that a correct core produces.

Usage: scripts/rv32im.py <program.elf> <log>

This is a second, independent implementation of the instruction set, for checking the
retire log of a core (scripts/check-retire-log.py). It has machine mode, the CSRs as
plain registers, and exceptions for ECALL, an illegal instruction and a misaligned
access. It has no devices, interrupts, atomics or caches, and it does not count cycles,
so its log has no `cycles` line. The program ends by writing CSR 0x8f4 (pass) or 0x8f3
(fail), as on the prototype. The exit status is 0 on a pass.
"""

import struct
import sys

MASK = 0xFFFFFFFF
MRET = 0x30200073
MTVEC, MEPC = 0x305, 0x341
EXIT_FAIL, EXIT_PASS = 0x8F3, 0x8F4


class Trap(Exception):
    """The instruction raises an exception, so it does not retire."""


def signed(value, bits=32):
    value &= (1 << bits) - 1
    return value - (1 << bits) if value >> (bits - 1) else value


def load_elf(path, size=16 << 20):
    """Return the memory image of a 32-bit little-endian ELF file."""
    with open(path, "rb") as file:
        data = file.read()
    if data[:6] != b"\x7fELF\x01\x01":
        raise ValueError(f"{path}: not a 32-bit little-endian ELF file")
    offset = struct.unpack_from("<I", data, 28)[0]
    memory = bytearray(size)
    for i in range(struct.unpack_from("<H", data, 44)[0]):
        kind, start, _, address, length, total = struct.unpack_from("<6I", data, offset + 32 * i)
        if kind == 1:
            if address + total > size:
                raise ValueError(f"{path}: a segment lies outside of memory")
            memory[address : address + length] = data[start : start + length]
    return memory


def branch_taken(funct3, a, b):
    if funct3 in (2, 3):
        raise Trap
    if funct3 < 2:
        taken = a == b
    elif funct3 < 6:
        taken = signed(a) < signed(b)
    else:
        taken = a < b
    return taken != bool(funct3 & 1)


def multiply_divide(funct3, a, b):
    sa, sb = signed(a), signed(b)
    if funct3 < 4:
        return (a * b, sa * sb >> 32, sa * b >> 32, a * b >> 32)[funct3]
    if funct3 == 4:
        return -1 if b == 0 else abs(sa) // abs(sb) * (1 if (sa < 0) == (sb < 0) else -1)
    if funct3 == 5:
        return MASK if b == 0 else a // b
    if funct3 == 6:
        return sa if b == 0 else abs(sa) % abs(sb) * (-1 if sa < 0 else 1)
    return a if b == 0 else a % b


def arithmetic(funct3, a, b, alternate, subtract):
    return (
        a - b if subtract else a + b,
        a << (b & 31),
        int(signed(a) < signed(b)),
        int(a < b),
        a ^ b,
        (signed(a) if alternate else a) >> (b & 31),
        a | b,
        a & b,
    )[funct3]


class Machine:
    def __init__(self, memory):
        self.memory = memory
        self.x = [0] * 32
        self.csr = {}
        self.pc = 0
        self.passed = None  # set when the program ends

    def address(self, base, offset, size):
        address = (base + offset) & MASK
        if address % size or address + size > len(self.memory):
            raise Trap
        return address

    def execute(self, insn):
        """Execute one instruction. Return the next PC, its result and its store."""
        pc, x = self.pc, self.x
        opcode, rd, funct3, funct7 = insn & 0x7F, insn >> 7 & 31, insn >> 12 & 7, insn >> 25
        a, b, imm = x[insn >> 15 & 31], x[insn >> 20 & 31], signed(insn >> 20, 12)
        if opcode == 0x37:
            return pc + 4, insn & 0xFFFFF000, None
        if opcode == 0x17:
            return pc + 4, pc + (insn & 0xFFFFF000), None
        if opcode == 0x6F:
            offset = (insn >> 31) << 20 | insn & 0xFF000 | (insn >> 20 & 1) << 11 | insn >> 20 & 0x7FE
            return pc + signed(offset, 21), pc + 4, None
        if opcode == 0x67 and funct3 == 0:
            return (a + imm) & ~1, pc + 4, None
        if opcode == 0x63:
            offset = (insn >> 31) << 12 | (insn >> 7 & 1) << 11 | insn >> 20 & 0x7E0 | insn >> 7 & 0x1E
            return pc + (signed(offset, 13) if branch_taken(funct3, a, b) else 4), None, None
        if opcode == 0x03 and funct3 in (0, 1, 2, 4, 5):
            size = 1 << (funct3 & 3)
            address = self.address(a, imm, size)
            value = int.from_bytes(self.memory[address : address + size], "little")
            return pc + 4, signed(value, 8 * size) if funct3 < 2 else value, None
        if opcode == 0x23 and funct3 < 3:
            size = 1 << funct3
            address = self.address(a, signed(funct7 << 5 | rd, 12), size)
            data = b & ((1 << 8 * size) - 1)
            self.memory[address : address + size] = data.to_bytes(size, "little")
            return pc + 4, None, (address, data)
        if opcode == 0x13:
            return pc + 4, arithmetic(funct3, a, imm & MASK, funct7 == 0x20, False), None
        if opcode == 0x33:
            if funct7 == 1:
                return pc + 4, multiply_divide(funct3, a, b), None
            if funct7 == 0 or (funct7 == 0x20 and funct3 in (0, 5)):
                return pc + 4, arithmetic(funct3, a, b, funct7 == 0x20, funct7 == 0x20), None
        if opcode == 0x0F:
            return pc + 4, None, None
        if insn == MRET:
            return self.csr.get(MEPC, 0), None, None
        if opcode == 0x73 and funct3 & 3:
            return pc + 4, self.access_csr(insn >> 20, funct3, a if funct3 < 4 else insn >> 15 & 31), None
        raise Trap

    def access_csr(self, number, funct3, operand):
        if number in (EXIT_FAIL, EXIT_PASS):
            self.passed = number == EXIT_PASS
            return None
        old = self.csr.get(number, 0)
        self.csr[number] = (operand, old | operand, old & ~operand)[(funct3 & 3) - 1]
        return old

    def step(self):
        """Run one instruction. Return its log line, or None when it does not retire."""
        pc, insn = self.pc, struct.unpack_from("<I", self.memory, self.pc)[0]
        try:
            following, value, store = self.execute(insn)
        except Trap:
            self.csr[MEPC] = pc
            self.pc = self.csr[MTVEC]
            return None
        if self.passed is not None:
            return None
        rd = insn >> 7 & 31
        line = f"{pc:08x} {insn:08x} "
        if value is None or rd == 0:
            line += "- - "
        else:
            self.x[rd] = value & MASK
            line += f"{rd} {self.x[rd]:08x} "
        self.pc = following & MASK
        return line + (f"{store[0]:08x} {store[1]:08x}" if store else "- -")


def run(memory, limit=3_000_000):
    """Return the log lines of a program and whether it passed."""
    machine, lines = Machine(memory), []
    for _ in range(limit):
        line = machine.step()
        if machine.passed is not None:
            return lines, machine.passed
        if line:
            lines.append(line)
    raise RuntimeError(f"the program did not end within {limit} instructions")


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    lines, passed = run(load_elf(sys.argv[1]))
    with open(sys.argv[2], "w", encoding="ascii") as file:
        file.writelines(line + "\n" for line in lines)
    sys.exit(0 if passed else 1)


if __name__ == "__main__":
    main()
