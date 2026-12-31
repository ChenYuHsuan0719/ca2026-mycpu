// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.util._

object AluOp extends ChiselEnum {
  val Add, Sub, Sll, Slt, Sltu, Xor, Srl, Sra, Or, And = Value
}

object BranchOp extends ChiselEnum {
  val None, Eq, Ne, Lt, Ge, Ltu, Geu, Jal, Jalr = Value
}

/** First operand of the ALU. */
object OperandA extends ChiselEnum { val Rs1, Pc, Zero = Value }

/** Second operand of the ALU. `Four` makes the return address of a jump. */
object OperandB extends ChiselEnum { val Rs2, Imm, Four, HartId = Value }

object ImmFormat extends ChiselEnum { val I, S, B, U, J = Value }

/** One decoded instruction. */
class MicroOp extends Bundle {
  val pc       = UInt(32.W)
  val insn     = UInt(32.W)
  val legal    = Bool() // the core implements this instruction
  val alu      = AluOp()
  val operandA = OperandA()
  val operandB = OperandB()
  val branch   = BranchOp()
  val imm      = UInt(32.W)
  val exit     = Bool() // write to a simulator control CSR, which ends the program
  val rs1      = UInt(5.W)
  val rs2      = UInt(5.W)
  val usesRs1  = Bool()
  val usesRs2  = Bool()
  val rd       = UInt(5.W)
  val writesRd = Bool() // false for x0
}

/** Decodes one instruction with a table: one row per instruction, one column per control signal. */
class Decoder extends Module {
  val io = IO(new Bundle {
    val pc   = Input(UInt(32.W))
    val insn = Input(UInt(32.W))
    val out  = Output(new MicroOp)
  })

  private val Y        = true.B
  private val N        = false.B
  private val NoBranch = BranchOp.None

  import AluOp._
  import BranchOp.{Eq, Ge, Geu, Jal, Jalr, Lt, Ltu, Ne}
  import ImmFormat.{B => FormatB, I => FormatI, J => FormatJ, S => FormatS, U => FormatU}
  import OperandA.{Pc, Rs1, Zero}
  import OperandB.{Four, HartId, Imm, Rs2}

  private def op(alu: AluOp.Type): List[Data]         = List(Y, alu, Rs1, Rs2, NoBranch, FormatI, N, Y, Y, Y)
  private def opImm(alu: AluOp.Type): List[Data]      = List(Y, alu, Rs1, Imm, NoBranch, FormatI, N, Y, N, Y)
  private def branch(kind: BranchOp.Type): List[Data] =
    List(Y, Add, Zero, Imm, kind, FormatB, N, Y, Y, N)

  // legal, ALU operation, operand A, operand B, branch, immediate, exit, reads rs1, reads rs2, writes rd
  private val illegal: List[Data]                = List(N, Add, Zero, Imm, NoBranch, FormatI, N, N, N, N)
  private val table: Array[(BitPat, List[Data])] = Array(
    BitPat("b?????????????????????????0110111") -> List(Y, Add, Zero, Imm, NoBranch, FormatU, N, N, N, Y), // LUI
    BitPat("b?????????????????????????0010111") -> List(Y, Add, Pc, Imm, NoBranch, FormatU, N, N, N, Y),   // AUIPC
    BitPat("b?????????????????????????1101111") -> List(Y, Add, Pc, Four, Jal, FormatJ, N, N, N, Y),       // JAL
    BitPat("b?????????????????000?????1100111") -> List(Y, Add, Pc, Four, Jalr, FormatI, N, Y, N, Y),      // JALR
    BitPat("b?????????????????000?????1100011") -> branch(Eq),                                             // BEQ
    BitPat("b?????????????????001?????1100011") -> branch(Ne),                                             // BNE
    BitPat("b?????????????????100?????1100011") -> branch(Lt),                                             // BLT
    BitPat("b?????????????????101?????1100011") -> branch(Ge),                                             // BGE
    BitPat("b?????????????????110?????1100011") -> branch(Ltu),                                            // BLTU
    BitPat("b?????????????????111?????1100011") -> branch(Geu),                                            // BGEU
    BitPat("b?????????????????000?????0010011") -> opImm(Add),                                             // ADDI
    BitPat("b?????????????????010?????0010011") -> opImm(Slt),                                             // SLTI
    BitPat("b?????????????????011?????0010011") -> opImm(Sltu),                                            // SLTIU
    BitPat("b?????????????????100?????0010011") -> opImm(Xor),                                             // XORI
    BitPat("b?????????????????110?????0010011") -> opImm(Or),                                              // ORI
    BitPat("b?????????????????111?????0010011") -> opImm(And),                                             // ANDI
    BitPat("b0000000??????????001?????0010011") -> opImm(Sll),                                             // SLLI
    BitPat("b0000000??????????101?????0010011") -> opImm(Srl),                                             // SRLI
    BitPat("b0100000??????????101?????0010011") -> opImm(Sra),                                             // SRAI
    BitPat("b0000000??????????000?????0110011") -> op(Add),                                                // ADD
    BitPat("b0100000??????????000?????0110011") -> op(Sub),                                                // SUB
    BitPat("b0000000??????????001?????0110011") -> op(Sll),                                                // SLL
    BitPat("b0000000??????????010?????0110011") -> op(Slt),                                                // SLT
    BitPat("b0000000??????????011?????0110011") -> op(Sltu),                                               // SLTU
    BitPat("b0000000??????????100?????0110011") -> op(Xor),                                                // XOR
    BitPat("b0000000??????????101?????0110011") -> op(Srl),                                                // SRL
    BitPat("b0100000??????????101?????0110011") -> op(Sra),                                                // SRA
    BitPat("b0000000??????????110?????0110011") -> op(Or),                                                 // OR
    BitPat("b0000000??????????111?????0110011") -> op(And),                                                // AND
    BitPat("b11110001010000000010?????1110011") -> List(
      Y,
      Add,
      Zero,
      HartId,
      NoBranch,
      FormatI,
      N,
      N,
      N,
      Y
    ), // CSRR mhartid
    BitPat("b100011110011?????001000001110011") -> List(
      Y,
      Add,
      Zero,
      Imm,
      NoBranch,
      FormatI,
      Y,
      Y,
      N,
      N
    ), // CSRW 0x8f3 (fail)
    BitPat("b100011110100?????001000001110011") -> List(
      Y,
      Add,
      Zero,
      Imm,
      NoBranch,
      FormatI,
      Y,
      Y,
      N,
      N
    ) // CSRW 0x8f4 (pass)
  )

  private val insn     = io.insn
  private val controls = ListLookup(insn, illegal, table)

  private def immediate(format: ImmFormat.Type): UInt = MuxLookup(format, 0.U(32.W))(
    Seq(
      FormatI -> Cat(Fill(20, insn(31)), insn(31, 20)),
      FormatS -> Cat(Fill(20, insn(31)), insn(31, 25), insn(11, 7)),
      FormatB -> Cat(Fill(20, insn(31)), insn(7), insn(30, 25), insn(11, 8), 0.U(1.W)),
      FormatU -> Cat(insn(31, 12), 0.U(12.W)),
      FormatJ -> Cat(Fill(12, insn(31)), insn(19, 12), insn(20), insn(30, 21), 0.U(1.W))
    )
  )

  io.out.pc       := io.pc
  io.out.insn     := insn
  io.out.legal    := controls(0).asInstanceOf[Bool]
  io.out.alu      := controls(1)
  io.out.operandA := controls(2)
  io.out.operandB := controls(3)
  io.out.branch   := controls(4)
  io.out.imm      := immediate(controls(5).asInstanceOf[ImmFormat.Type])
  io.out.exit     := controls(6).asInstanceOf[Bool]
  io.out.rs1      := insn(19, 15)
  io.out.rs2      := insn(24, 20)
  io.out.usesRs1  := controls(7).asInstanceOf[Bool]
  io.out.usesRs2  := controls(8).asInstanceOf[Bool]
  io.out.rd       := insn(11, 7)
  io.out.writesRd := controls(9).asInstanceOf[Bool] && insn(11, 7) =/= 0.U
}
