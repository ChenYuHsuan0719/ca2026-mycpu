// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.util._

/** One retired instruction. */
class Retirement extends Bundle {
  val pc       = UInt(32.W)
  val insn     = UInt(32.W)
  val rd       = UInt(5.W)
  val writesRd = Bool()
  val value    = UInt(32.W)
}

/** The end of the program: a write to a simulator control CSR. */
class ProgramExit extends Bundle {
  val failed = Bool()
  val code   = UInt(32.W)
}

/** One entry of the reorder buffer. */
class RobEntry(p: CoreParams) extends Bundle {
  val uop     = new MicroOp
  val source1 = new Source(p)
  val source2 = new Source(p)
  val taken   = Bool()
  val target  = UInt(32.W)
}

/** Reorder buffer. An instruction enters in program order after rename, waits in its entry for its
  * operands, issues to an integer unit out of order, and leaves in program order. The entries take
  * the place of a separate issue queue, as in the prototype.
  *
  * A result stays in its entry until the instruction retires, and only then does it reach the
  * register file. An entry reads its operands when it issues, from the place that its source names.
  */
class ReorderBuffer(p: CoreParams) extends Module {
  val io = IO(new Bundle {
    val dispatch      = Flipped(Decoupled(new RenamedGroup(p)))
    val dispatchIndex = Output(Vec(p.decodeWidth, UInt(p.robIndexBits.W)))
    val issue         = Vec(p.issueWidth, Valid(new ExecuteRequest(p)))
    val result        = Flipped(Vec(p.issueWidth, Valid(new ExecuteResult(p))))
    val retiring      = Output(UInt(p.robEntries.W))
    val retire        = Vec(p.retireWidth, Valid(new Retirement))
    val redirect      = Valid(UInt(32.W)) // the entries after the retired ones are dropped
    val exit          = Valid(new ProgramExit)
  })
  private type Index = UInt

  private val head      = RegInit(0.U(p.robIndexBits.W))       // the oldest entry
  private val count     = RegInit(0.U((p.robIndexBits + 1).W)) // the entries in use
  private val valid     = RegInit(VecInit(Seq.fill(p.robEntries)(false.B)))
  private val done      = Reg(Vec(p.robEntries, Bool()))       // the result is in `values`
  private val entries   = Reg(Vec(p.robEntries, new RobEntry(p)))
  private val values    = Reg(Vec(p.robEntries, UInt(32.W)))
  private val registers = RegInit(VecInit(Seq.fill(32)(0.U(32.W))))

  // Indices wrap around, because the number of entries is a power of two.
  private def after(index: Index, distance: UInt): Index = (index + distance)(p.robIndexBits - 1, 0)

  // ---- Issue: the oldest entries whose operands are ready ----
  private def available(source: Source): Bool = !source.inRob || done(source.index)
  private def read(source: Source): UInt      =
    Mux(source.inRob, values(source.index), registers(source.index(4, 0)))

  private val operandsReady = VecInit(entries.map { entry =>
    (!entry.uop.usesRs1 || available(entry.source1)) && (!entry.uop.usesRs2 || available(entry.source2))
  })
  private val canIssue = VecInit(Seq.tabulate(p.robEntries) { i =>
    valid(i) && !done(i) && operandsReady(i) && entries(i).uop.legal && !entries(i).uop.exit
  }).asUInt

  // Bit k of `waiting` is the entry k places after the head, so the lowest set bit is the oldest one.
  private var waiting: UInt = (Cat(canIssue, canIssue) >> head)(p.robEntries - 1, 0)
  for (port <- io.issue) {
    val index = after(head, PriorityEncoder(waiting))
    val entry = entries(index)
    port.valid         := waiting.orR
    port.bits.uop      := entry.uop
    port.bits.robIndex := index
    port.bits.rs1      := read(entry.source1)
    port.bits.rs2      := read(entry.source2)
    waiting = waiting & (waiting - 1.U) // clear the lowest set bit
  }

  for (result <- io.result) {
    when(result.valid) {
      done(result.bits.robIndex)           := true.B
      values(result.bits.robIndex)         := result.bits.value
      entries(result.bits.robIndex).taken  := result.bits.taken
      entries(result.bits.robIndex).target := result.bits.target
    }
  }

  // ---- Retire: finished entries from the head on, up to the first taken branch ----
  private val retireIndex = VecInit(Seq.tabulate(p.retireWidth)(k => after(head, k.U)))
  private val retires     = Wire(Vec(p.retireWidth, Bool()))
  for (k <- 0 until p.retireWidth) {
    val index    = retireIndex(k)
    val follows  = if (k == 0) true.B else retires(k - 1) && !entries(retireIndex(k - 1)).taken
    val uop      = entries(index).uop
    val retiring = io.retire(k)
    retires(k)             := follows && valid(index) && done(index)
    retiring.valid         := retires(k)
    retiring.bits.pc       := uop.pc
    retiring.bits.insn     := uop.insn
    retiring.bits.rd       := uop.rd
    retiring.bits.writesRd := uop.writesRd
    retiring.bits.value    := values(index)
    // Of two writes to the same register, the last connection wins: that of the younger one.
    when(retires(k)) {
      valid(index) := false.B
      when(uop.writesRd) { registers(uop.rd) := values(index) }
    }
  }
  private val retired = PopCount(retires)
  io.retiring := retires
    .zip(retireIndex)
    .map { case (now, index) => Mux(now, UIntToOH(index, p.robEntries), 0.U) }
    .reduce(_ | _)

  // Fetch follows the fall-through path, so a taken branch always continues at another address.
  private val redirects = VecInit(retires.zip(retireIndex).map { case (now, index) => now && entries(index).taken })
  io.redirect.valid := redirects.asUInt.orR
  io.redirect.bits  := Mux1H(redirects, retireIndex.map(entries(_).target))

  // A source that names a retiring entry follows its value into the register file.
  for (entry <- entries; source <- Seq(entry.source1, entry.source2)) {
    when(source.inRob && io.retiring(source.index)) {
      source.inRob := false.B
      source.index := entries(source.index).uop.rd
    }
  }

  // ---- Dispatch: a whole group into the entries after the last one ----
  private val slots = io.dispatch.bits
  for (slot <- 0 until p.decodeWidth) {
    val index = after(head, count + PopCount(slots.valid.take(slot)))
    io.dispatchIndex(slot) := index
    when(io.dispatch.fire && slots.valid(slot)) {
      valid(index)           := true.B
      done(index)            := false.B
      entries(index).uop     := slots.uop(slot)
      entries(index).source1 := slots.source1(slot)
      entries(index).source2 := slots.source2(slot)
    }
  }
  io.dispatch.ready := count <= (p.robEntries - p.decodeWidth).U && !io.redirect.valid

  head  := after(head, retired)
  count := count - retired + Mux(io.dispatch.fire, PopCount(slots.valid), 0.U)
  when(io.redirect.valid) {
    valid.foreach(_ := false.B)
    count := 0.U
  }

  // ---- What only the oldest instruction may do ----
  private val oldest = entries(head)
  io.exit.valid       := valid(head) && oldest.uop.exit && operandsReady(head)
  io.exit.bits.failed := !oldest.uop.insn(22) // CSR 0x8f3, not 0x8f4
  io.exit.bits.code   := read(oldest.source1)

  assert(!valid(head) || oldest.uop.legal, "pc %x: instruction %x is not implemented", oldest.uop.pc, oldest.uop.insn)
  assert(
    !io.redirect.valid || io.redirect.bits(1, 0) === 0.U,
    "a jump to the misaligned address %x, which needs an exception",
    io.redirect.bits
  )
  assert(PopCount(valid) === count, "the count does not match the entries in use")
}
