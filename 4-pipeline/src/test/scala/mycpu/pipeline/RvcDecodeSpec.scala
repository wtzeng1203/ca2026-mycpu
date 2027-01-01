// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.pipeline

import chisel3._
import chisel3.simulator.scalatest.ChiselSim
import mycpu.common.{Cext, TestTools}
import org.scalatest.flatspec.AnyFlatSpec

/** The hardware decoder of 16-bit instructions ([[Rvc]]) against docs/rvc/classes.csv, which objdump
  * and Spike have checked. Every one of the 65,536 halfwords is compared, one quadrant (bits 1:0)
  * per test:
  *   - the class and the disposition are those of the table;
  *   - a 16-bit instruction that executes has the expansion of the table;
  *   - a 16-bit encoding that traps expands to 0 (rule B8 of docs/rvc/rules.md).
  *
  * The expansion of a `long` halfword is not checked: the aligner passes the whole word on.
  */
class RvcDecodeSpec extends AnyFlatSpec with ChiselSim {
  private case class Row(half: Int, cls: String, executes: Boolean, expansion: String, asm: String)

  // the classes as the table names them, in the order of RvcClass
  private val classes = Seq("long", "legal", "sequence", "hint", "reserved", "custom", "illegal")

  /** The table, with the disposition for `cext`. */
  private def table(cext: Cext): Seq[Row] = {
    val source = scala.io.Source.fromFile(TestTools.root.resolve("docs/rvc/classes.csv").toFile)
    try {
      val lines  = source.getLines()
      val header = lines.next().split(",").toSeq
      assert(header == Seq("halfword", "section", "class", "none", "c", "zcb", "zcmp", "expansion", "asm"))
      val column = header.indexOf(cext.name)
      lines.map { line =>
        val c = line.split(",", -1)
        Row(Integer.parseInt(c(0), 16), c(2), c(column) == "execute", c(7), c(8))
      }.toList
    } finally source.close()
  }

  private def show(cls: String, executes: Boolean, inst: String): String =
    s"$cls, ${if (executes) "execute" else "trap"}, inst $inst"

  for (cext <- Seq[Cext](Cext.C)) {
    lazy val rows = table(cext)
    for (quadrant <- 0 to 3)
      s"Rvc with CEXT=$cext" should s"decode quadrant $quadrant as the table does" in {
        val chosen = rows.filter(r => (r.half & 3) == quadrant)
        assert(chosen.size == 0x4000)
        assert(RvcClass.all.size == classes.size)
        simulate(new Rvc(cext)) { c =>
          val differences = chosen.flatMap { r =>
            c.io.half.poke(r.half.U)
            val cls      = classes(c.io.cls.peek().litValue.toInt)
            val executes = c.io.execute.peek().litToBoolean
            val inst     = f"${c.io.inst.peek().litValue.toLong}%08x"
            val wanted   =
              if (r.cls == "long") inst // not checked
              else if (r.executes) r.expansion
              else "00000000"
            val got  = show(cls, executes, inst)
            val want = show(r.cls, r.executes, wanted)
            Option.when(got != want)(f"${r.half}%04x ${r.asm}: table: $want; Rvc: $got")
          }
          assert(
            differences.isEmpty,
            s"${differences.size} of ${chosen.size} halfwords differ:\n  ${differences.take(12).mkString("\n  ")}"
          )
        }
      }
  }
}
