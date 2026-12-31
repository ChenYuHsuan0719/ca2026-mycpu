// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.util._

/** The core: fetch, decode, rename and dispatch in order, issue out of order, retire in order. */
class Core(p: CoreParams = CoreParams()) extends Module {
  val io = IO(new Bundle {
    val hartId   = Input(UInt(5.W))
    val memory   = new LineReadPort(p)
    val retire   = Vec(p.retireWidth, Valid(new Retirement))
    val redirect = Valid(UInt(32.W))
    val exit     = Valid(new ProgramExit)
  })
  private val fetch  = Module(new Fetch(p))
  private val rename = Module(new Rename(p))
  private val rob    = Module(new ReorderBuffer(p))
  private val flush  = rob.io.redirect.valid

  io.memory <> fetch.io.memory
  fetch.io.redirect := rob.io.redirect

  // Two pipeline registers: fetch to decode, and decode to rename and dispatch.
  private val fetched = Queue(fetch.io.out, 1, pipe = true, flush = Some(flush))
  private val decoded = Wire(Decoupled(new DecodedGroup(p)))
  fetched.ready      := decoded.ready
  decoded.valid      := fetched.valid
  decoded.bits.valid := fetched.bits.valid
  for (slot <- 0 until p.decodeWidth) {
    val decoder = Module(new Decoder)
    decoder.io.pc          := fetched.bits.pc + (4 * slot).U
    decoder.io.insn        := fetched.bits.insn(slot)
    decoded.bits.uop(slot) := decoder.io.out
  }
  rename.io.in <> Queue(decoded, 1, pipe = true, flush = Some(flush))
  rename.io.robIndex := rob.io.dispatchIndex
  rename.io.retiring := rob.io.retiring
  rename.io.flush    := flush
  rob.io.dispatch <> rename.io.out

  for ((issue, result) <- rob.io.issue.zip(rob.io.result)) {
    val unit = Module(new IntegerUnit(p))
    unit.io.hartId := io.hartId
    unit.io.in     := issue
    result         := unit.io.out
  }

  io.retire   := rob.io.retire
  io.redirect := rob.io.redirect
  io.exit     := rob.io.exit
}
