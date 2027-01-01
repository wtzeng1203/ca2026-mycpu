// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.pipeline

import java.security.MessageDigest

import mycpu.common._
import mycpu.csrtrap.T3
import org.scalatest.flatspec.AnyFlatSpec

/** The random programs with 16-bit instructions (`RandomProgramX`, `Compress`) on the golden model:
  * they end as they are built to, and together they have every instruction of each `CEXT`.
  */
class RandomRvcSpec extends AnyFlatSpec {
  private val seeds = 0L until 200L

  /** What the golden model does in the program of `seed`, which must exit with 0. */
  private def run(seed: Long, cext: Cext): Seq[IssRetire] = {
    val source = RandomProgramX(seed, m = true, csr = true, cext = cext)
    val iss    = T3.model(cext = cext)(IssSample.Model).load(MemImage(AsmX(source), MemMap.ramBase))
    val trace  = iss.run(20000)
    assert(iss.exit.contains(0), s"$cext, seed $seed: ${trace.takeRight(3).mkString("\n")}")
    // the handler also exits with 0 only for an ecall, and the program has one
    assert(trace.count(_.trap.isDefined) == 1, s"$cext, seed $seed")
    // a core's registers start unknown: the program writes each one before it reads it
    val written = scala.collection.mutable.Set(0)
    for (r <- trace.takeWhile(_ => written.size < 32)) {
      val i = if (AsmX.is16(r.inst)) AsmX.decode16(r.inst).map(_.ops.head) else AsmX.decode(r.inst)
      for (i <- i if i.name != "lui" && i.name != "auipc" && !AsmX.isCsr(i.name))
        assert(written(i.rs1) && written(i.rs2), s"$cext, seed $seed: $r")
      written += r.rd
    }
    trace
  }

  "Without compressed instructions, RandomProgramX" should "give the same programs as before it had them" in {
    val digest = MessageDigest.getInstance("SHA-256")
    for (seed <- 0L until 500L; (m, csr) <- Seq((false, false), (true, false), (true, true)))
      digest.update(RandomProgramX(seed, m, csr).getBytes("UTF-8"))
    // of the source of commit 71004e7
    assert(
      digest.digest.map(b => f"$b%02x").mkString == "962357a1e018729eae88cddec4920e63955e6902efff6321b091c80da633b15e"
    )
  }

  for (cext <- Cext.all.filter(_.c))
    s"The random programs for CEXT=$cext" should "end, and together have every instruction that it adds" in {
      val traces = seeds.map(run(_, cext))
      val short  = traces.flatten.filter(r => r.inst != 0 && AsmX.is16(r.inst))
      val seen   = short.map(_.inst).distinct.flatMap(AsmX.decode16)
      val want   = (0L to 0xffffL).flatMap(AsmX.decode16).filter(_.executes(cext)).map(_.name).toSet - "c.ebreak"
      assert(seen.map(_.name).toSet == want)

      val long   = traces.flatten.filter(r => r.trap.isEmpty && !AsmX.is16(r.inst))
      val across = long.count(_.pc % 4 == 2)
      assert(long.exists(_.pc % 4 == 0) && across > 1000, s"$across instructions across two words")
      // a jump or branch to the second half of a word, which drops the first half
      assert(
        traces.flatten
          .exists(r => r.nextPc % 4 == 2 && r.nextPc != r.pc && r.nextPc != r.pc + 2 && r.nextPc != r.pc + 4)
      )
      info(s"${short.size} instructions of 16 bits and ${long.size} of 32, $across across two words")
    }

  "The random programs for CEXT=zcmp" should "push and pop every list of registers, and bring sp back" in {
    val lists = scala.collection.mutable.Map.empty[String, Set[Int]].withDefaultValue(Set.empty)
    for (seed <- seeds) {
      val trace = run(seed, Cext.Zcmp)
      for (r <- trace if r.uop.exists(_.last); i <- AsmX.decode16(r.inst) if i.args.head.startsWith("{"))
        lists(i.name) += (r.inst >> 4 & 15).toInt
      val sp = trace.filter(_.rd == 2).map(_.rdValue)
      assert(sp.forall(_ % 4 == 0) && sp.last == sp.head, s"seed $seed: sp")
    }
    for (name <- Seq("cm.push", "cm.pop", "cm.popret", "cm.popretz"))
      assert(lists(name) == (4 to 15).toSet, name)
  }
}
