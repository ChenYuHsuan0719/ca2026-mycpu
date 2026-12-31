// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import _root_.circt.stage.ChiselStage
import chisel3._
import chisel3.util._

/** The simulated machine, with the ports that the prototype's top module has in simulation, so that
  * the prototype's own harness drives both. Its port names have no `io_` prefix.
  */
class SimTop(p: CoreParams = CoreParams(), ramBytes: BigInt = BigInt(512) << 20) extends RawModule {
  require(p.retireWidth <= SimTop.RetireSlots)
  import SimTop.RetireSlots

  val clk_in = IO(Input(Clock()))
  val ireset = IO(Input(Bool()))
  val cpu_id = IO(Input(UInt(5.W)))

  // Traces on stderr: the harness option -p prints the retired instructions, -d the redirects.
  val simd_enable       = IO(Input(Bool()))
  val pipe_enable       = IO(Input(Bool()))
  val simd_trace_enable = IO(Input(Bool()))

  // What retires in this cycle, slot 0 first (see sim/retire_log.h of the prototype).
  val retire_valid    = IO(Output(UInt(RetireSlots.W)))
  val retire_wen      = IO(Output(UInt(RetireSlots.W)))
  val retire_trap     = IO(Output(UInt(RetireSlots.W)))
  val retire_redirect = IO(Output(UInt(RetireSlots.W)))
  val retire_rd       = IO(Output(UInt((5 * RetireSlots).W)))
  val retire_pc       = IO(Output(UInt((32 * RetireSlots).W)))
  val retire_insn     = IO(Output(UInt((32 * RetireSlots).W)))
  val retire_value    = IO(Output(UInt((32 * RetireSlots).W)))
  val retire_addr     = IO(Output(UInt((32 * RetireSlots).W)))
  val retire_data     = IO(Output(UInt((32 * RetireSlots).W)))
  val retire_target   = IO(Output(UInt((32 * RetireSlots).W)))
  val sim_exit        = IO(Output(Bool()))
  val sim_fail        = IO(Output(Bool()))

  val uart_tx  = IO(Output(Bool()))
  val uart_rx  = IO(Input(Bool()))
  val uart_rts = IO(Output(Bool()))
  val uart_cts = IO(Input(Bool()))

  // Boot from an SD card, which this machine does not have.
  val block_count_0 = IO(Input(UInt(32.W)))
  val block_addr_0  = IO(Input(UInt(32.W)))
  val block_count_1 = IO(Input(UInt(32.W)))
  val block_addr_1  = IO(Input(UInt(32.W)))
  val gpio_pads     = IO(Input(UInt(32.W)))

  // The prototype holds its reset for some cycles after `ireset` ends. The same delay here keeps the
  // cycle counts of the two comparable.
  private val lengthener = withClockAndReset(clk_in, ireset)(RegInit(7.U(3.W)))
  when(lengthener =/= 0.U) { lengthener := lengthener - 1.U }
  private val reset = withClock(clk_in)(ShiftRegister(ireset || lengthener =/= 0.U, 3))

  withClockAndReset(clk_in, reset) {
    val core   = Module(new Core(p))
    val memory = Module(new SimMemory(p, ramBytes))
    memory.io.read <> core.io.memory
    core.io.hartId := cpu_id

    val slots = VecInit(core.io.retire ++ Seq.fill(RetireSlots - p.retireWidth)(0.U.asTypeOf(Valid(new Retirement))))
    retire_valid := VecInit(slots.map(_.valid)).asUInt
    retire_wen   := VecInit(slots.map(_.bits.writesRd)).asUInt
    retire_rd    := VecInit(slots.map(_.bits.rd)).asUInt
    retire_pc    := VecInit(slots.map(_.bits.pc)).asUInt
    retire_insn  := VecInit(slots.map(_.bits.insn)).asUInt
    retire_value := VecInit(slots.map(_.bits.value)).asUInt
    // There are no exceptions, interrupts and stores yet. The log finds the target of a jump by itself.
    retire_trap     := 0.U
    retire_redirect := 0.U
    retire_target   := 0.U
    retire_addr     := 0.U
    retire_data     := 0.U
    sim_exit        := core.io.exit.valid
    sim_fail        := core.io.exit.bits.failed

    // There is no UART yet: both outputs are idle.
    uart_tx  := true.B
    uart_rts := true.B
    assert(uart_rx && !uart_cts, "input on the UART, which is not implemented")
    assert(
      !gpio_pads(0),
      "boot from an SD card is not implemented (%x %x %x %x)",
      block_addr_0,
      block_count_0,
      block_addr_1,
      block_count_1
    )

    // The counters behind the harness's --stats.
    val cycles  = RegInit(0.U(64.W)).suggestName("cycles")
    val retired = RegInit(0.U(64.W)).suggestName("retired")
    cycles  := cycles + 1.U
    retired := retired + PopCount(retire_valid)
    dontTouch(cycles)
    dontTouch(retired)

    when(simd_enable && simd_trace_enable) {
      for (slot <- core.io.retire) {
        when(slot.valid) { printf(cf"D ${slot.bits.pc}%x ${slot.bits.insn}%x ${slot.bits.value}%x\n") }
      }
    }
    when(pipe_enable && core.io.redirect.valid) { printf(cf"R ${core.io.redirect.bits}%x\n") }
    when(core.io.exit.valid) {
      when(core.io.exit.bits.failed) {
        printf(cf"FAIL: ${core.io.exit.bits.code}%x\n")
      }.otherwise {
        printf(cf"FINISHED: ${core.io.exit.bits.code}%x\n")
      }
      stop()
    }
  }
}

object SimTop {

  /** Retirement slots of the harness, which are those of the prototype. */
  val RetireSlots = 8
}

/** `sbt "ooo/runMain ooo.EmitSimTop <dir>"` writes `<dir>/SimTop.sv`, one file with the whole design. */
object EmitSimTop extends App {
  // The options of mycpu.common.TopGen, for the same reasons.
  private val firtoolOptions = Array(
    "-disable-all-randomization",
    "-strip-debug-info",
    "-default-layer-specialization=enable"
  )
  require(args.length == 1, "usage: EmitSimTop <output directory>")
  private val verilog = ChiselStage.emitSystemVerilog(new SimTop, Array.empty, firtoolOptions)
  Files.createDirectories(Paths.get(args(0)))
  Files.write(Paths.get(args(0), "SimTop.sv"), verilog.getBytes(StandardCharsets.UTF_8))
}
