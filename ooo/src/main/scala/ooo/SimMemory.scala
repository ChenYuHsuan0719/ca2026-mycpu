// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.util._

/** Boot ROM at the reset PC: hart ID in a0, address of the device tree in a1, jump to address 0. */
object BootRom {
  val instructions: Seq[Long] = Seq(
    0xf1402573L, // csrr a0, mhartid
    0xfffe05b7L, // lui  a1, 0xfffe0
    0x49425637L, // lui  a2, 0x49425
    0x34f60613L, // addi a2, a2, 0x34f
    0x00000067L  // jr   zero
  )
  def line(bytes: Int): UInt = {
    require(4 * instructions.length <= bytes, "the boot ROM is one line")
    instructions.zipWithIndex.map { case (word, i) => BigInt(word) << (32 * i) }.sum.U((8 * bytes).W)
  }
}

/** Memory of the simulation: the RAM from address 0, and the boot ROM from the reset PC. A line
  * arrives one cycle after its request. The harness writes the program into `ram` before reset ends.
  */
class SimMemory(p: CoreParams, ramBytes: BigInt) extends Module {
  val io            = IO(new Bundle { val read = Flipped(new LineReadPort(p)) })
  private val lines = ramBytes / p.lineBytes
  require(isPow2(lines), "the RAM must be a power of two")

  val ram = Mem(lines, UInt(p.lineBits.W))

  // The core has no stores yet, so nothing writes this port. dontTouch hides that from firtool, which
  // otherwise takes a RAM that is never written for a constant and removes it.
  private val write = Wire(Valid(new Bundle {
    val line = UInt(log2Ceil(lines).W)
    val data = UInt(p.lineBits.W)
  }))
  write := 0.U.asTypeOf(write)
  dontTouch(write)
  when(write.valid) { ram(write.bits.line) := write.bits.data }

  private val line   = io.read.request.bits
  private val inRom  = line === (p.resetPc / p.lineBytes).U
  private val answer = RegNext(io.read.request.valid, false.B)
  io.read.request.ready  := true.B
  io.read.response.valid := answer
  io.read.response.bits  := RegEnable(
    Mux(inRom, BootRom.line(p.lineBytes), ram(line(log2Ceil(lines) - 1, 0))),
    io.read.request.valid
  )
}
