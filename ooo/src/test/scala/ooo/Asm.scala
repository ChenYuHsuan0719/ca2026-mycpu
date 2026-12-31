// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

/** Encodes the few instructions that the tests use. */
object Asm {
  private def bits(value: Int, high: Int, low: Int): Long = (value.toLong >> low) & ((1L << (high - low + 1)) - 1)

  private def immediateType(funct3: Int, rd: Int, rs1: Int, imm: Int, opcode: Int): Long =
    bits(imm, 11, 0) << 20 | rs1.toLong << 15 | funct3.toLong << 12 | rd.toLong << 7 | opcode

  def addi(rd: Int, rs1: Int, imm: Int): Long = immediateType(0, rd, rs1, imm, 0x13)
  def jalr(rd: Int, rs1: Int, imm: Int): Long = immediateType(0, rd, rs1, imm, 0x67)
  def add(rd: Int, rs1: Int, rs2: Int): Long  =
    rs2.toLong << 20 | rs1.toLong << 15 | rd.toLong << 7 | 0x33

  def bne(rs1: Int, rs2: Int, offset: Int): Long =
    bits(offset, 12, 12) << 31 | bits(offset, 10, 5) << 25 | rs2.toLong << 20 | rs1.toLong << 15 | 1L << 12 |
      bits(offset, 4, 1) << 8 | bits(offset, 11, 11) << 7 | 0x63

  /** Ends the program: CSR 0x8f4 for a pass, 0x8f3 for a failure. */
  def exit(rs1: Int, pass: Boolean = true): Long =
    (if (pass) 0x8f4L else 0x8f3L) << 20 | rs1.toLong << 15 | 1L << 12 | 0x73
}
