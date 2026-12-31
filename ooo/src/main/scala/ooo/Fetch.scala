// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.util._

/** Read port of a line of memory: at most one request is outstanding. */
class LineReadPort(p: CoreParams) extends Bundle {
  val request  = Decoupled(UInt((32 - log2Ceil(p.lineBytes)).W)) // line address
  val response = Flipped(Valid(UInt(p.lineBits.W)))
}

/** The instructions of one aligned fetch block. A jump into the middle of a block leaves the
  * instructions before its target invalid.
  */
class FetchGroup(p: CoreParams) extends Bundle {
  val pc    = UInt(32.W) // of slot 0
  val valid = Vec(p.decodeWidth, Bool())
  val insn  = Vec(p.decodeWidth, UInt(32.W))
}

/** Fetches one block per cycle from the line it holds, and predicts that no branch is taken. */
class Fetch(p: CoreParams) extends Module {
  val io = IO(new Bundle {
    val memory   = new LineReadPort(p)
    val redirect = Flipped(Valid(UInt(32.W)))
    val out      = Decoupled(new FetchGroup(p))
  })
  private val lineShift  = log2Ceil(p.lineBytes)
  private val blockShift = log2Ceil(p.blockBytes)

  private val pc        = RegInit(p.resetPc.U(32.W))
  private val waiting   = RegInit(false.B)
  private val lineValid = RegInit(false.B)
  private val lineTag   = Reg(UInt((32 - lineShift).W))
  private val line      = Reg(UInt(p.lineBits.W))

  private val hit = lineValid && lineTag === (pc >> lineShift)
  io.memory.request.valid := !hit && !waiting
  io.memory.request.bits  := pc >> lineShift
  when(io.memory.request.fire) {
    waiting   := true.B
    lineValid := false.B
    lineTag   := pc >> lineShift
  }
  // A redirect during the wait is harmless: the line then arrives with a tag that does not match.
  when(io.memory.response.valid) {
    waiting   := false.B
    lineValid := true.B
    line      := io.memory.response.bits
  }

  private val blocks = VecInit(Seq.tabulate(p.lineBytes / p.blockBytes) { i =>
    line(8 * p.blockBytes * (i + 1) - 1, 8 * p.blockBytes * i)
  })
  private val block = if (blocks.length == 1) blocks(0) else blocks(pc(lineShift - 1, blockShift))
  private val first = if (p.decodeWidth == 1) 0.U else pc(blockShift - 1, 2)

  io.out.valid   := hit && !io.redirect.valid
  io.out.bits.pc := Cat(pc >> blockShift, 0.U(blockShift.W))
  for (i <- 0 until p.decodeWidth) {
    io.out.bits.valid(i) := i.U >= first
    io.out.bits.insn(i)  := block(32 * i + 31, 32 * i)
  }

  when(io.redirect.valid) {
    pc := io.redirect.bits
  }.elsewhen(io.out.fire) {
    pc := io.out.bits.pc + p.blockBytes.U
  }
}
