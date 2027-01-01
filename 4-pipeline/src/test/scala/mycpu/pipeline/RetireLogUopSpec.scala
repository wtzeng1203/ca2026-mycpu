// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.pipeline

import mycpu.common._
import mycpu.csrtrap.T3
import org.scalatest.flatspec.AnyFlatSpec

/** Version 3 of the retire log: the `uop=<k>/<n>` of a micro-operation (docs/rvc/rules.md, L1 to
  * L8), and version 2, which has none. The logs are those of a perfect core, or one of them with
  * one thing wrong.
  */
class RetireLogUopSpec extends AnyFlatSpec {
  import RetireLogSpec.{perfect, recount}

  private val base  = MemMap.ramBase
  private val exit  = f"li t6, 0x${MemMap.simCtrlBase}%x; sw zero, ${MemMap.SimCtrl.Exit}(t6)"
  private val model = T3.model(cext = Cext.Zcmp)

  /** `source` with every `half <a>, <b>` a word of two 16-bit instructions. */
  private def image(source: String): MemImage = {
    val halves = """half\s+(\w+), (\w+)""".r
    MemImage(AsmX(halves.replaceAllIn(source, m => s".word ${m.group(2)} << 16 | ${m.group(1)}")), base)
  }

  private def replay(image: MemImage, log: Seq[String]): CoSimResult =
    CoSim2.replay(RetireLog.cycles(log.iterator), image, model)

  /** `log` must be refused, or differ from the model, with every one of `texts` in the report. */
  private def wrong(image: MemImage, log: Seq[String])(texts: String*): Unit = {
    val report =
      try replay(image, log).mismatch.getOrElse(fail("no mismatch"))
      catch { case e: RetireLogException => e.getMessage }
    for (t <- texts) assert(report.contains(t), report)
  }

  // 4 instructions, then cm.push {ra, s0-s1}, -16; cm.pop {ra, s0-s1}, 16
  private val frames = image(s"auipc sp, 0; addi sp, sp, 0x400; li s0, 1; li s1, 2; half 0xb862, 0xba62; $exit")
  private val log    = perfect(frames, model)
  private val first  = log.indexWhere(_.endsWith(" uop=1/4"))

  // the second store of cm.push {ra, s0}, -16 is below the RAM; the handler moves sp and returns
  private val faults = image(s"""
      auipc t0, 0
      addi  sp, t0, 4
      addi  t1, t0, 36
      csrw  mtvec, t1
      half  0xb852, 0x0001
      li    t6, 0x${MemMap.simCtrlBase.toHexString}
      sw    zero, ${MemMap.SimCtrl.Exit}(t6)
    1:
      j     1b
      nop
      addi  sp, t0, 0x400
      mret
  """)
  private val faulting = perfect(faults, model)
  private val fault    = faulting.indexWhere(_.contains("trap=00000007"))

  "RetireLog.parse" should "read uop, and read a record without it as before" in {
    val v2 = "pc=8000043c inst=0000b862 next=8000043c rd=0 val=00000000 mem=w:800014bc:4:00000000 csr=- " +
      "trap=- halt=0 mip=-"
    def uop(line: String) = RetireLog.parse(line) match {
      case RetireLog.Record(r, _) => r.uop
      case other                  => fail(s"$other")
    }
    assert(uop(v2).isEmpty)
    for ((text, k, n) <- Seq(("1/4", 1, 4), ("4/4", 4, 4), ("10/16", 10, 16)))
      assert(uop(s"$v2 uop=$text").contains(Uop(k, n)))
    for (text <- Seq("0/4", "5/4", "1/17", "1", "-", "1/", "01/4", "a/4")) {
      val e = intercept[RetireLogException](RetireLog.parse(s"$v2 uop=$text"))
      assert(e.getMessage.contains("uop"), text)
    }
    val trap = s"${v2.replace("trap=-", "trap=00000007:7ffffffc")} uop=2/4"
    assert(intercept[RetireLogException](RetireLog.parse(trap)).getMessage.contains("a trap is no micro-operation"))
  }

  "A log of version 3" should "have a line for each micro-operation and count the instruction once" in {
    assert(
      log.slice(first, first + 8).map(_.split(" uop=").last) == (1 to 4).map(k => s"$k/4") ++ (1 to 4).map(k => s"$k/4")
    )
    val result = replay(frames, log)
    assert(result.mismatch.isEmpty && result.exit.contains(0), result.mismatch)
    // auipc, addi, 2 li, 2 cm.*, li t6 (1 instruction), sw
    assert(result.records == 14 && log.last == "end cycles=14 instret=8 exit=0")
    val stalling = perfect(frames, model, i => i % 3) // idle cycles may come between micro-operations
    assert(replay(frames, stalling).mismatch.isEmpty)
  }

  it should "be refused if micro-operations are missing, repeated or out of order" in {
    for (i <- 1 until 4) // without number i + 1
      wrong(frames, recount(log.patch(first + i, Nil, 1)))("is followed by neither the next one nor its exception")
    wrong(frames, recount(log.patch(first, Nil, 1)))("the micro-operations before this one are missing")
    wrong(frames, recount(log.patch(first + 1, Seq(log(first)), 0)))("is followed by neither")
    wrong(frames, recount(log.patch(first + 1, Seq(log(first + 2), log(first + 1)), 2)))("is followed by neither")
  }

  it should "be refused if it ends inside an instruction, unless the harness stopped the run" in {
    val cut = log.take(first + 2)
    wrong(frames, recount(cut :+ "end cycles=0 instret=0 exit=0"))("the program ended after micro-operation 2/4")
    wrong(frames, cut)("the log has no `end` line")
    val stopped = RetireLog.cycles(recount(cut :+ "end cycles=0 instret=0 stop=timeout").iterator)
    assert(stopped.size == first + 2 && stopped.end.exists(e => e.instret == 4 && e.stopped.contains("timeout")))
  }

  it should "differ from the model if a micro-operation does something else" in {
    wrong(frames, log.updated(first + 1, log(first + 1).replace(":00000001 csr", ":00000003 csr")))("mem.data")
    val jumped = log(first + 2).replaceAll("next=\\w+", "next=80000012")
    wrong(frames, log.updated(first + 2, jumped))("nextPc")
    // a core that reports the instruction as a whole, without uop
    wrong(frames, recount(log.patch(first, Seq(log(first + 3).split(" uop=").head), 4)))("uop: core none, model 1/4")
  }

  "An exception inside an instruction" should "be one trap line without uop, after the lines of what was done" in {
    assert(faulting(fault - 1).endsWith("uop=1/3") && !faulting(fault).contains("uop="))
    assert(faulting(fault).startsWith("pc=80000010 inst=0000b852 "), "the pc is that of the instruction")
    val again = faulting.drop(fault + 1).dropWhile(!_.contains("uop=")).take(3)
    assert(again.map(_.split(" uop=").last) == Seq("1/3", "2/3", "3/3"), "after mret it starts again")
    val result = replay(faults, faulting)
    assert(result.mismatch.isEmpty && result.exit.contains(0), result.mismatch)
  }

  it should "not have a commit line for the micro-operation that traps" in {
    val commit = faulting(fault - 1).replace("uop=1/3", "uop=2/3")
    wrong(faults, recount(faulting.patch(fault, Seq(commit), 0)))("mem")
  }

  "An interrupt inside an instruction" should "be refused" in {
    val taken = "pc=80000010 inst=00000000 next=80000000 rd=0 val=00000000 mem=- csr=- trap=80000003:00000000 halt=0 " +
      "mip=00000008"
    wrong(frames, recount(log.patch(first + 1, Seq(taken), 0)))("is followed by neither")
  }

  "The model of the checker" should "have the compressed extensions it is given, and no other" in {
    for (cext <- Cext.all.filterNot(_.zcmp)) {
      val result = CoSim2.replay(RetireLog.cycles(log.iterator), frames, T3.model(cext = cext))
      assert(result.mismatch.exists(_.contains("trap")), s"$cext: ${result.mismatch}")
    }
  }

  "A log of version 2" should "still be read" in {
    val old  = image(s"li a0, 3; li a1, 4; mul a2, a0, a1; $exit")
    val text = perfect(old, model)
    assert(text.forall(!_.contains("uop")) && replay(old, text).mismatch.isEmpty)
  }
}
