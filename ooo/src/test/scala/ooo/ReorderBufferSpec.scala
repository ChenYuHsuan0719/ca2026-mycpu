// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.simulator.scalatest.ChiselSim
import org.scalatest.flatspec.AnyFlatSpec

class ReorderBufferSpec extends AnyFlatSpec with ChiselSim {
  private val p = CoreParams()

  "ReorderBuffer" should "issue a ready instruction before an older one that waits" in {
    simulate(new ReorderBuffer(p)) { c =>
      c.reset.poke(true.B)
      c.clock.step()
      c.reset.poke(false.B)
      // Entry 0 writes x5, entry 1 reads entry 0, and entry 2 reads only the register file.
      c.io.dispatch.valid.poke(true.B)
      for (slot <- 0 until p.decodeWidth) {
        val uop = c.io.dispatch.bits.uop(slot)
        c.io.dispatch.bits.valid(slot).poke((slot < 3).B)
        uop.legal.poke(true.B)
        uop.usesRs1.poke(true.B)
        uop.usesRs2.poke(false.B)
        uop.exit.poke(false.B)
        uop.rd.poke((5 + slot).U)
        uop.writesRd.poke(true.B)
        c.io.dispatch.bits.source1(slot).inRob.poke((slot == 1).B)
        c.io.dispatch.bits.source1(slot).index.poke(0.U)
      }
      c.clock.step()
      c.io.dispatch.valid.poke(false.B)

      c.io.issue(0).bits.robIndex.expect(0.U)
      c.io.issue(1).valid.expect(true.B)
      c.io.issue(1).bits.robIndex.expect(2.U)
      c.io.issue(2).valid.expect(false.B)

      // Entry 2 finishes first. It must not retire before entries 0 and 1.
      c.io.result(0).valid.poke(true.B)
      c.io.result(0).bits.taken.poke(false.B)
      c.io.result(0).bits.robIndex.poke(2.U)
      c.io.result(0).bits.value.poke(33.U)
      c.clock.step()
      c.io.retire(0).valid.expect(false.B)
      c.io.issue(0).bits.robIndex.expect(0.U)
      c.io.issue(1).valid.expect(false.B)

      c.io.result(0).bits.robIndex.poke(0.U)
      c.io.result(0).bits.value.poke(11.U)
      c.clock.step()
      c.io.result(0).valid.poke(false.B)
      c.io.retire(0).valid.expect(true.B)
      c.io.retire(1).valid.expect(false.B)
      c.io.issue(0).bits.robIndex.expect(1.U)
      c.io.issue(0).bits.rs1.expect(11.U) // from entry 0

      // Entry 0 retires in this step, so entry 1 now finds the value in the register file.
      c.clock.step()
      c.io.retire(0).valid.expect(false.B)
      c.io.issue(0).bits.robIndex.expect(1.U)
      c.io.issue(0).bits.rs1.expect(11.U)

      c.io.result(0).valid.poke(true.B)
      c.io.result(0).bits.robIndex.poke(1.U)
      c.io.result(0).bits.value.poke(22.U)
      c.clock.step()
      c.io.retire(0).bits.value.expect(22.U)
      c.io.retire(1).valid.expect(true.B)
      c.io.retire(1).bits.value.expect(33.U)
    }
  }
}
