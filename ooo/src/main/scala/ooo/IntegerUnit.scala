// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.util._

/** An instruction whose operands are read. */
class ExecuteRequest(p: CoreParams) extends Bundle {
  val uop      = new MicroOp
  val robIndex = UInt(p.robIndexBits.W)
  val rs1      = UInt(32.W)
  val rs2      = UInt(32.W)
}

class ExecuteResult(p: CoreParams) extends Bundle {
  val robIndex = UInt(p.robIndexBits.W)
  val value    = UInt(32.W)
  val taken    = Bool() // the program continues at `target`, not at the next instruction
  val target   = UInt(32.W)
}

/** Integer unit: the ALU, and the comparison and target of a branch. It answers in the same cycle. */
class IntegerUnit(p: CoreParams) extends Module {
  val io = IO(new Bundle {
    val hartId = Input(UInt(5.W))
    val in     = Flipped(Valid(new ExecuteRequest(p)))
    val out    = Valid(new ExecuteResult(p))
  })
  private val uop = io.in.bits.uop
  private val rs1 = io.in.bits.rs1
  private val rs2 = io.in.bits.rs2

  private val a = MuxLookup(uop.operandA, 0.U)(Seq(OperandA.Rs1 -> rs1, OperandA.Pc -> uop.pc))
  private val b = MuxLookup(uop.operandB, uop.imm)(
    Seq(OperandB.Rs2 -> rs2, OperandB.Four -> 4.U, OperandB.HartId -> io.hartId)
  )
  private val shift = b(4, 0)

  io.out.valid         := io.in.valid
  io.out.bits.robIndex := io.in.bits.robIndex
  io.out.bits.value    := MuxLookup(uop.alu, a + b)(
    Seq(
      AluOp.Sub  -> (a - b),
      AluOp.Sll  -> (a << shift)(31, 0),
      AluOp.Slt  -> (a.asSInt < b.asSInt).asUInt,
      AluOp.Sltu -> (a < b).asUInt,
      AluOp.Xor  -> (a ^ b),
      AluOp.Srl  -> (a >> shift),
      AluOp.Sra  -> (a.asSInt >> shift).asUInt,
      AluOp.Or   -> (a | b),
      AluOp.And  -> (a & b)
    )
  )

  private val equal = rs1 === rs2
  private val less  = rs1.asSInt < rs2.asSInt
  private val below = rs1 < rs2
  io.out.bits.taken := MuxLookup(uop.branch, false.B)(
    Seq(
      BranchOp.Eq   -> equal,
      BranchOp.Ne   -> !equal,
      BranchOp.Lt   -> less,
      BranchOp.Ge   -> !less,
      BranchOp.Ltu  -> below,
      BranchOp.Geu  -> !below,
      BranchOp.Jal  -> true.B,
      BranchOp.Jalr -> true.B
    )
  )
  // JALR clears bit 0 of its target. The offsets of the others are even.
  private val base = Mux(uop.branch === BranchOp.Jalr, rs1, uop.pc)
  io.out.bits.target := (base + uop.imm) & "hfffffffe".U
}
