// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.soc

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import chisel3._

/** The SoC for synthesis: only the UART and VGA pins leave the chip. */
class SynthSoc(config: SocConfig) extends Module {
  require(!config.obs, "a synthesized design has no probes")

  val io = IO(new Bundle {
    val uartTxd   = Output(Bool())
    val uartRxd   = Input(Bool())
    val vgaTick   = Output(Bool())
    val vgaHsync  = Output(Bool())
    val vgaVsync  = Output(Bool())
    val vgaActive = Output(Bool())
    val vgaRgb    = Output(UInt(24.W))
  })

  val soc = Module(new Soc(config))

  // simulation-only inputs: no program loading, no phone events
  soc.io.load           := 0.U.asTypeOf(chiselTypeOf(soc.io.load))
  soc.io.phoneEvent.get := 0.U.asTypeOf(chiselTypeOf(soc.io.phoneEvent.get))

  soc.io.uartRxd := io.uartRxd
  io.uartTxd     := soc.io.uartTxd
  io.vgaTick     := soc.io.vga.tick
  io.vgaHsync    := soc.io.vga.hsync
  io.vgaVsync    := soc.io.vga.vsync
  io.vgaActive   := soc.io.vga.active
  io.vgaRgb      := soc.io.vga.rgb
}

/** `sbt "soc/runMain mycpu.soc.EmitSynth <dir> [variant=<name>] [cext=<name>]"`: writes
  * `<dir>/SynthSoc.sv` for Yosys, with the firtool options of the bootcamp's `Yosys.verilog`.
  */
object EmitSynth {

  /** The same for every synthesized design. */
  val fixed: Map[String, String] = Map("obs" -> "0", "syncRead" -> "1", "ramBytes" -> "65536")

  def main(args: Array[String]): Unit = {
    val (dir, params) = Emit
      .parse(args)
      .filter(_._2.keySet.subsetOf(Set("variant", "cext")))
      .getOrElse {
        System.err.println("usage: EmitSynth <output dir> [variant=<Forward|EarlyBranch>] [cext=<none|c|zcb|zcmp>]")
        sys.exit(2)
      }
    val config  = Emit.config(Map("variant" -> "Forward") ++ params ++ fixed)
    val verilog = riscv.Yosys.verilog(new SynthSoc(config))
    Files.createDirectories(Paths.get(dir))
    Files.write(Paths.get(dir, "SynthSoc.sv"), verilog.getBytes(StandardCharsets.UTF_8))
  }
}
