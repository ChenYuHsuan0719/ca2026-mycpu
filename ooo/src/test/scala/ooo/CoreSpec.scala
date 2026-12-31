// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.simulator.scalatest.ChiselSim
import chisel3.util._
import org.scalatest.flatspec.AnyFlatSpec

/** The core with a program at its reset PC, which here is address 0. */
class CoreBench(program: Seq[Long]) extends Module {
  private val p = CoreParams(resetPc = 0)
  val io        = IO(new Bundle {
    val retire = Vec(p.retireWidth, Valid(new Retirement))
    val exit   = Valid(new ProgramExit)
  })
  private val core  = Module(new Core(p))
  private val words = p.lineBytes / 4
  private val lines = VecInit(program.padTo(2 * words, 0L).grouped(words).toSeq.map { line =>
    line.zipWithIndex.map { case (word, i) => BigInt(word) << (32 * i) }.sum.U(p.lineBits.W)
  })
  core.io.hartId                := 0.U
  core.io.memory.request.ready  := true.B
  core.io.memory.response.valid := RegNext(core.io.memory.request.valid, false.B)
  core.io.memory.response.bits  := RegNext(
    Mux(
      core.io.memory.request.bits < lines.length.U,
      lines(core.io.memory.request.bits(log2Up(lines.length) - 1, 0)),
      0.U
    )
  )
  io.retire := core.io.retire
  io.exit   := core.io.exit
}

class CoreSpec extends AnyFlatSpec with ChiselSim {
  import Asm._

  private case class Retired(cycle: Int, pc: Int, rd: Int, value: Long)

  /** Runs a program to its exit. Returns what retired, in order, and the exit code. */
  private def run(program: Seq[Long]): (Seq[Retired], Long) = {
    var log  = Vector.empty[Retired]
    var code = -1L
    simulate(new CoreBench(program)) { c =>
      c.reset.poke(true.B)
      c.clock.step()
      c.reset.poke(false.B)
      var cycle = 0
      while (!c.io.exit.valid.peek().litToBoolean) {
        assert(cycle < 2000, "the program does not end")
        for (slot <- c.io.retire if slot.valid.peek().litToBoolean) {
          val rd = if (slot.bits.writesRd.peek().litToBoolean) slot.bits.rd.peek().litValue.toInt else 0
          log :+= Retired(cycle, slot.bits.pc.peek().litValue.toInt, rd, slot.bits.value.peek().litValue.toLong)
        }
        c.clock.step()
        cycle += 1
      }
      code = c.io.exit.bits.code.peek().litValue.toLong
    }
    (log, code)
  }

  "Core" should "give each instruction of a dependent chain the newest value" in {
    val (log, code) = run(Seq.tabulate(20)(i => addi(5, 5, i + 1)) :+ exit(5))
    assert(log.map(_.pc) == Seq.tabulate(20)(4 * _))
    assert(log.map(_.value) == (1 to 20).scanLeft(0)(_ + _).tail.map(_.toLong))
    assert(code == 210)
  }

  it should "retire more than one instruction per cycle when they are independent" in {
    val (log, _) = run(Seq.tabulate(24)(i => addi(i + 1, 0, i)) :+ exit(1))
    assert(log.groupBy(_.cycle).values.map(_.size).max >= 4)
  }

  it should "keep the younger of two writes to a register that retire together" in {
    val (_, code) =
      run(Seq(addi(5, 0, 1), addi(5, 0, 2), addi(6, 0, 3), addi(5, 5, 40)) ++ Seq.fill(12)(addi(0, 0, 0)) :+ exit(5))
    assert(code == 42)
  }

  it should "wrap around the reorder buffer without losing an instruction" in {
    val body = Seq.tabulate(100)(i => add(5 + i % 3, 5 + (i + 1) % 3, 5 + (i + 2) % 3))
    val x    = Array(1L, 2L, 3L)
    for (i <- 0 until 100) x(i % 3) = (x((i + 1) % 3) + x((i + 2) % 3)) & 0xffffffffL
    val (log, code) = run(Seq(addi(5, 0, 1), addi(6, 0, 2), addi(7, 0, 3)) ++ body :+ exit(5))
    assert(log.size == 103)
    assert(code == x(0))
  }

  it should "drop the instructions after a taken branch, also from the middle of a block" in {
    // 5 iterations. The branch goes to slot 1 of the first block.
    val (log, code) = run(Seq(addi(8, 0, 5), addi(9, 9, 3), addi(8, 8, -1), bne(8, 0, -8), addi(10, 9, 0), exit(10)))
    assert(log.map(_.pc) == 0 +: Seq.fill(5)(Seq(4, 8, 12)).flatten :+ 16)
    assert(code == 15)
  }

  it should "link and jump through a register" in {
    val (log, code) = run(Seq(addi(5, 0, 17), jalr(1, 5, 0), addi(6, 0, 1), addi(6, 0, 2), exit(1)))
    assert(log.map(_.pc) == Seq(0, 4)) // JALR clears bit 0 of its target
    assert(code == 8)
  }
}
