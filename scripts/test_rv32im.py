# SPDX-License-Identifier: MIT
"""Unit tests of the interpreter behind scripts/check-retire-log.py. They need no toolchain."""

import struct
import unittest

import rv32im

MIN = 0x80000000
EXIT = 0x8F451073  # csrw 0x8f4, a0


def run(*words):
    memory = bytearray(4096)
    struct.pack_into(f"<{len(words)}I", memory, 0, *words)
    return rv32im.run(memory, 100)


class Interpreter(unittest.TestCase):
    def test_log_lines(self):
        lines, passed = run(
            0x06400293,  # addi x5, x0, 100
            0x00102013,  # slti x0, x0, 1
            0x20500023,  # sb x5, 512(x0)
            EXIT,
        )
        self.assertTrue(passed)
        self.assertEqual(
            lines,
            [
                "00000000 06400293 5 00000064 - -",
                "00000004 00102013 - - - -",
                "00000008 20500023 - - 00000200 00000064",
            ],
        )

    def test_an_exception_does_not_retire(self):
        lines, _ = run(
            0x01000293,  # addi x5, x0, 16
            0x30529073,  # csrw mtvec, x5
            0x00000073,  # ecall
            0x00000013,  # nop, not reached
            0x34102373,  # csrr x6, mepc
            EXIT,
        )
        self.assertEqual([line[:8] for line in lines], ["00000000", "00000004", "00000010"])
        self.assertEqual(lines[-1], "00000010 34102373 6 00000008 - -")

    def test_division_corner_cases(self):
        def divide(funct3, a, b):
            return rv32im.multiply_divide(funct3, a, b) & rv32im.MASK

        self.assertEqual(divide(4, 7, 0), rv32im.MASK)
        self.assertEqual(divide(5, 7, 0), rv32im.MASK)
        self.assertEqual(divide(6, 7, 0), 7)
        self.assertEqual(divide(7, 7, 0), 7)
        self.assertEqual(divide(4, MIN, rv32im.MASK), MIN)
        self.assertEqual(divide(6, MIN, rv32im.MASK), 0)
        self.assertEqual(divide(4, -7 & rv32im.MASK, 2), -3 & rv32im.MASK)
        self.assertEqual(divide(6, -7 & rv32im.MASK, 2), -1 & rv32im.MASK)

    def test_failure_is_reported(self):
        self.assertEqual(run(0x8F351073), ([], False))  # csrw 0x8f3, a0


if __name__ == "__main__":
    unittest.main()
