// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.common

import org.scalatest.flatspec.AnyFlatSpec

/** The 16-bit decoder of the model ([[AsmX.decode16]]) against docs/rvc/classes.csv, which
  * objdump and Spike have checked. Every one of the 65,536 halfwords is compared.
  */
class Decode16Spec extends AnyFlatSpec {
  private case class Row(half: Int, cls: String, executes: Map[String, Boolean], expansion: Seq[Long], asm: String)

  private lazy val rows: Seq[Row] = {
    val source = scala.io.Source.fromFile(TestTools.root.resolve("docs/rvc/classes.csv").toFile)
    try {
      val lines = source.getLines()
      assert(lines.next() == "halfword,section,class,none,c,zcb,zcmp,expansion,asm")
      lines.map { line =>
        val c     = line.split(",", -1)
        val words = c(7).split(" ").filter(_.nonEmpty).map(java.lang.Long.parseLong(_, 16)).toSeq
        Row(
          Integer.parseInt(c(0), 16),
          c(2),
          Cext.all.map(_.name).zip(c.slice(3, 7).map(_ == "execute")).toMap,
          words,
          c(8)
        )
      }.toList
    } finally source.close()
  }

  /** The first differences, or nothing. */
  private def same(differences: Seq[String]) =
    assert(differences.isEmpty, s"${differences.size} differences:\n  ${differences.take(10).mkString("\n  ")}")

  "AsmX.decode16" should "execute a halfword for a CEXT exactly when the table says so" in {
    assert(rows.map(_.half) == (0 until 0x10000))
    same(
      for (
        r <- rows if r.cls != "long"; cext <- Cext.all; model = AsmX.decode16(r.half).exists(_.executes(cext))
        if model != r.executes(cext.name)
      ) yield f"${r.half}%04x ${r.asm}: CEXT=$cext: table ${r.executes(cext.name)}, model $model"
    )
    same(for (r <- rows if r.cls == "long" && AsmX.decode16(r.half).isDefined) yield f"${r.half}%04x is long")
    for (r <- rows) assert(AsmX.is16(r.half) == (r.cls != "long"))
  }

  it should "expand it into the same instructions" in {
    def hex(words: Seq[Long]) = words.map(w => f"$w%08x").mkString(" ")
    same(
      for (r <- rows; i <- AsmX.decode16(r.half); words = i.ops.map(AsmX.encode) if words != r.expansion)
        yield f"${r.half}%04x ${r.asm}: table ${hex(r.expansion)}, model ${hex(words)}"
    )
    same(
      for (r <- rows; i <- AsmX.decode16(r.half) if i.sequence != (r.cls == "sequence")) yield f"${r.half}%04x ${r.cls}"
    )
  }

  "AsmX.disassemble16" should "show the instruction and the operands of the table" in {
    val jumps = Set("c.j", "c.jal", "c.beqz", "c.bnez")
    val shown = rows.filter(r => r.executes("zcmp") && r.cls != "long")
    same(shown.flatMap { r =>
      val fields = r.asm.split(" ").toSeq
      // the table has the offset of a jump, which is its target from pc 0
      val last = if (jumps(fields.head)) f"0x${fields.last.toInt}%x" else fields.last
      val want = (fields.init :+ last).mkString(" ")
      val text = AsmX.disassemble16(r.half)
      Option.when(text.replace(",", "") != want)(s"table $want, model $text")
    })
    assert(AsmX.disassemble16(0xa001, pc = 0x80000010L) == "c.j 0x80000010")
    assert(AsmX.disassemble16(0xb862) == "cm.push {ra, s0-s1}, -16")
    assert(AsmX.disassemble16(0x0000) == ".2byte 0x0000")
  }
}
