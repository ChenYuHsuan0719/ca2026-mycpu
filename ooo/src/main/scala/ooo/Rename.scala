// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.util._

/** Where the newest value of a register is: in the register file (`index` is the register), or in the
  * reorder buffer (`index` is the entry of the instruction that writes it).
  */
class Source(p: CoreParams) extends Bundle {
  val inRob = Bool()
  val index = UInt(p.robIndexBits.W)
}

/** Decoded instructions, in program order from slot 0. A slot that is not valid is skipped. */
class DecodedGroup(p: CoreParams) extends Bundle {
  val valid = Vec(p.decodeWidth, Bool())
  val uop   = Vec(p.decodeWidth, new MicroOp)
}

/** Decoded instructions with the sources of their operands. */
class RenamedGroup(p: CoreParams) extends Bundle {
  val valid   = Vec(p.decodeWidth, Bool())
  val uop     = Vec(p.decodeWidth, new MicroOp)
  val source1 = Vec(p.decodeWidth, new Source(p))
  val source2 = Vec(p.decodeWidth, new Source(p))
}

/** Renames registers. The index of a ROB entry is the new name of the register that it writes, so no
  * other physical registers are needed. When the entry retires, its value moves to the register file
  * and the register maps back to itself.
  */
class Rename(p: CoreParams) extends Module {
  val io = IO(new Bundle {
    val in       = Flipped(Decoupled(new DecodedGroup(p)))
    val out      = Decoupled(new RenamedGroup(p))
    val robIndex = Input(Vec(p.decodeWidth, UInt(p.robIndexBits.W))) // the entry that each slot will get
    val retiring = Input(UInt(p.robEntries.W))                       // the entries that retire in this cycle
    val flush    = Input(Bool())                                     // no instruction in flight is left
  })
  private def inRegisterFile(register: Int): Source = {
    val source = Wire(new Source(p))
    source.inRob := false.B
    source.index := register.U
    source
  }
  private def inEntry(index: UInt): Source = {
    val source = Wire(new Source(p))
    source.inRob := true.B
    source.index := index
    source
  }

  private val table = RegInit(VecInit(Seq.tabulate(32)(inRegisterFile)))

  // The table after the retirements of this cycle.
  private val settled = VecInit(table.zipWithIndex.map { case (source, register) =>
    Mux(source.inRob && io.retiring(source.index), inRegisterFile(register), source)
  })

  private val uops                                    = io.in.bits.uop
  private def writes(slot: Int, register: UInt): Bool =
    io.in.bits.valid(slot) && uops(slot).writesRd && uops(slot).rd === register

  /** The source of a register for an instruction that follows the first `slots` slots of the group. */
  private def lookup(register: UInt, slots: Int): Source =
    (0 until slots).foldLeft(settled(register): Source) { (older, slot) =>
      Mux(writes(slot, register), inEntry(io.robIndex(slot)), older)
    }

  io.out.valid      := io.in.valid
  io.in.ready       := io.out.ready
  io.out.bits.valid := io.in.bits.valid
  io.out.bits.uop   := uops
  for (slot <- 0 until p.decodeWidth) {
    io.out.bits.source1(slot) := lookup(uops(slot).rs1, slot)
    io.out.bits.source2(slot) := lookup(uops(slot).rs2, slot)
  }

  for (register <- 0 until 32) {
    when(io.flush) {
      table(register) := inRegisterFile(register)
    }.elsewhen(io.out.fire) {
      table(register) := lookup(register.U, p.decodeWidth)
    }.otherwise {
      table(register) := settled(register)
    }
  }
}
