// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.pipeline

import chisel3.{assert => _, _}
import chisel3.simulator.scalatest.ChiselSim
import chisel3.util.experimental.BoringUtils
import mycpu.common._
import mycpu.csrtrap.T3
import org.scalatest.Assertions._
import org.scalatest.flatspec.AnyFlatSpec

/** What the aligner has in a cycle, for [[AlignerTop]]. */
class AlignerProbe extends Bundle {
  val pc       = UInt(32.W) // the next instruction for ID
  val left     = Bool()     // it keeps a half of the last word
  val word     = Bool()     // the queue has a word for it
  val upper    = UInt(16.W) // the second half of that word
  val redirect = Bool()     // the fetch starts again
  val fencei   = Bool()     // ... because of a fence.i
}

/** [[Top]] with an [[AlignerProbe]] output. */
class AlignerTop(config: PipelineConfig, iWait: WaitSpec) extends Top(config = config, iWait = iWait) {
  val probe           = IO(Output(new AlignerProbe))
  private val aligner = cpu.aligner.get
  private val word    = BoringUtils.tapAndRead(cpu.fetch.io.deq.bits.inst)
  probe.pc       := BoringUtils.tapAndRead(aligner.pc)
  probe.left     := BoringUtils.tapAndRead(aligner.left_valid)
  probe.word     := BoringUtils.tapAndRead(cpu.fetch.io.deq.valid)
  probe.upper    := word(31, 16)
  probe.redirect := BoringUtils.tapAndRead(cpu.fetch.io.redirect.valid)
  probe.fencei   := BoringUtils.tapAndRead(cpu.id_fencei)
}

/** Traps, interrupts and redirects around instructions that have 16 bits or start in the middle of a
  * word (docs/rvc/rules.md: A3 to A9, B1 to B8), on every variant, without wait states and with
  * random ones. Every run is compared with the golden model, record by record, and the values that
  * the rules give are checked again here.
  */
class RvcTrapSpec extends AnyFlatSpec with ChiselSim {
  private val waits = Seq("no wait states" -> WaitSpec.none, "random wait states" -> WaitSpec.Random(5, 1))

  for (cext <- Seq[Cext](Cext.C); variant <- T4.variants)
    s"The $variant pipeline with CEXT=$cext" should "trap and redirect precisely at every halfword" in {
      val landed = for ((name, wait) <- waits) yield {
        var seen = RvcTrapSpec.Landed(Map.empty, 0)
        simulate(new AlignerTop(PipelineConfig(variant, cext = cext), wait)) { c =>
          def run(image: MemImage): RvcTrapSpec.Ran = {
            val states = IndexedSeq.newBuilder[RvcTrapSpec.AlignerState]
            val cycles = T3.capture(c, image) {
              val p = c.probe
              states += RvcTrapSpec.AlignerState(
                p.pc.peek().litValue.toLong,
                p.left.peek().litToBoolean,
                p.word.peek().litToBoolean,
                p.upper.peek().litValue.toLong,
                p.redirect.peek().litToBoolean,
                p.fencei.peek().litToBoolean
              )
            }
            val result = CoSim2.replay(cycles.iterator, image, T3.model(cext = cext))
            result.mismatch.foreach(m => fail(m))
            assert(result.exit.contains(0), s"exit ${result.exit}")
            RvcTrapSpec.Ran(result.trace, cycles.map(_.retire).toIndexedSeq, states.result())
          }
          for ((what, check) <- RvcTrapSpec.checks(cext)) withClue(s"$name, $what: ")(check(run))
          seen = withClue(s"$name, an interrupt in any cycle: ")(RvcTrapSpec.interrupts(run))
        }
        seen
      }
      // in one run or the other, an interrupt came at every step of such a fetch, also with nothing older
      assert(landed.flatMap(_.phases.keys).toSet == RvcTrapSpec.allPhases)
      assert(landed.map(_.alone).sum > 0, "no interrupt while the pipeline waited for such an instruction")
      for ((l, (name, _)) <- landed.zip(waits))
        info(s"$name: ${l.phases.map { case (p, n) => s"$p $n" }.mkString(", ")}; alone ${l.alone}")
    }
}

object RvcTrapSpec {

  /** The values of an [[AlignerProbe]]. */
  case class AlignerState(pc: Long, left: Boolean, word: Boolean, upper: Long, redirect: Boolean, fencei: Boolean)

  /** A run that agreed with the golden model: its records, and per cycle the record and the aligner. */
  case class Ran(trace: Seq[IssRetire], cycles: IndexedSeq[Option[IssRetire]], aligner: IndexedSeq[AlignerState]) {
    val traps: Seq[IssRetire]   = trace.filter(_.trap.isDefined)
    def reg(name: String): Long = T3.reg(trace, name)
  }

  /** How far the fetch of an instruction across two words is, when a redirect comes: whether the
    * aligner keeps its first half, and whether the queue has the next word.
    */
  case class Phase(left: Boolean, word: Boolean) {
    override def toString: String = (left, word) match {
      case (false, false) => "no word yet"
      case (false, true)  => "the first word arrived"
      case (true, false)  => "waiting for the second word"
      case (true, true)   => "both halves there"
    }
  }

  /** How many of the interrupts of [[interrupts]] met each phase, and how many came while that fetch was
    * all that was left to do, so that only the aligner knew the pc.
    */
  case class Landed(phases: Map[Phase, Int], alone: Int)
  val allPhases: Set[Phase] = (for (l <- Seq(false, true); w <- Seq(false, true)) yield Phase(l, w)).toSet

  // ---- programs: `riscv.Asm` takes a 32-bit instruction only at a word address, so one that starts in
  // the middle of a word is written as two halfwords

  private case class Row(half: Int, section: String, cls: String, executes: Map[String, Boolean], asm: String)

  /** docs/rvc/classes.csv, without the first halves of 32-bit instructions. */
  private lazy val table: Seq[Row] = {
    val source = scala.io.Source.fromFile(TestTools.root.resolve("docs/rvc/classes.csv").toFile)
    try
      source
        .getLines()
        .drop(1)
        .map(_.split(",", -1))
        .filter(_(2) != "long")
        .map { c =>
          val executes = Cext.all.map(_.name).zip(c.slice(3, 7).map(_ == "execute")).toMap
          Row(Integer.parseInt(c(0), 16), c(1), c(2), executes, c(8))
        }
        .toList
    finally source.close()
  }
  private lazy val halfOf: Map[String, Int] = table.filter(_.asm.nonEmpty).map(r => r.asm -> r.half).toMap

  /** The 16-bit instruction `asm`, as the table writes it. */
  private def short(asm: String): String = f".half 0x${halfOf(asm)}%04x  # $asm"
  private def halves(word: Long): String = f".half 0x${word & 0xffff}%04x, 0x${word >>> 16}%04x"

  /** The 32-bit instruction `asm` in the middle of a word. */
  private def across(asm: String): String = s"${halves(AsmX(asm).head)}  # $asm"
  private val nop: String                 = ".half 0x0001"
  private val never: String               = ".half 0x0000" // illegal: nothing may execute it

  private val end: Long = MemMap.ramBase + MemMap.ramBytes // the first address after the RAM

  private def assembled(source: String): (MemImage, Map[String, Long]) = {
    val p = AsmX.assemble(source)
    (MemImage(p), p.symbols)
  }

  /** One or two encodings (the lowest and the highest) of every kind that traps with `cext`: of each
    * section and class, for each value of the bits that select an instruction.
    */
  private def trapping(cext: Cext): Seq[Int] = {
    def kind(r: Row) = {
      val (quadrant, funct3) = (r.half & 3, r.half >> 13)
      val more               = if (funct3 == 4 || (quadrant == 2 && funct3 == 5)) r.half >> 10 & 7 else 0
      (r.section, r.cls, quadrant, funct3, more)
    }
    table
      .filterNot(_.executes(cext.name))
      .groupBy(kind)
      .values
      .toSeq
      .flatMap(g => Seq(g.head, g.last))
      .map(_.half)
      .distinct
      .sorted
  }

  /** The checks but for the interrupts: each gets a function that runs a program. */
  def checks(cext: Cext): Seq[(String, (MemImage => Ran) => Unit)] = Seq(
    "a 16-bit encoding that must trap" -> { run =>
      val cases      = for (half <- trapping(cext); offset <- Seq(0, 2)) yield (half, offset)
      val (image, s) = assembled(T3.frame(cases.zipWithIndex.map { case ((half, offset), i) =>
        s"""
          la    t4, next$i
          ${if (offset == 2) nop else ""}
        bad$i:
          .half $half
          ${if (offset == 0) never else ""}
        next$i:"""
      }.mkString))
      val ran  = run(image)
      val want = cases.zipWithIndex.map { case ((half, _), i) => (s(s"bad$i"), half.toLong, Trap(Trap.Illegal, half)) }
      assert(ran.traps.map(r => (r.pc, r.inst, r.trap.get)) == want, "pc, inst and mtval")
      assert(ran.traps.forall(r => r.rd == 0 && r.mem.isEmpty))
      assert(want.size > 100, "the kinds of the table")
    },
    "other traps in the middle of a word" -> { run =>
      val (image, s) = assembled(T3.frame(s"""
          li    a5, 0x30000000      # no device there
          la    t4, 1f
          $nop
        brk: ${short("c.ebreak")}
        1:
          la    t4, 1f
          $nop
        bad: ${halves(0xffffffffL)}
          $never
        1:
          la    t4, 1f
          $nop
        env: ${across("ecall")}
          $never
        1:
          la    t4, 1f
          $nop
        get: ${short("c.lw a1 0(a5)")}
        1:
      """))
      val ran = run(image)
      assert(
        ran.traps.map(r => (r.pc, r.inst, r.trap.get)) == Seq(
          (s("brk"), 0x9002L, Trap(Trap.Breakpoint, s("brk"))),
          (s("bad"), 0xffffffffL, Trap(Trap.Illegal, 0xffffffffL)),
          (s("env"), 0x73L, Trap(Trap.EcallM, 0)),
          (s("get"), halfOf("c.lw a1 0(a5)").toLong, Trap(Trap.LoadAccessFault, 0x30000000L))
        )
      )
    },
    "a fetch that fails" -> { run =>
      def last(asm: String) = halfOf(asm).toLong << 16 | 1 // c.nop and a 16-bit instruction
      val add               = AsmX("addi a1, a1, 100").head
      // the last word of the RAM, where to jump, and the pc and the mtval of the trap
      val cases = Seq(
        (last("c.addi a1 1"), end - 2, Some((end, end))), // a 16-bit instruction, then nothing
        (add << 16 | 1, end - 2, Some((end - 2, end))),   // the second half is missing
        (add, end - 4, Some((end, end))),                 // a whole word, then nothing
        (1L, end + 2, Some((end + 2, end + 2))),          // the first half, in the middle of a word
        (1L, MemMap.ramBase - 2, Some((MemMap.ramBase - 2, MemMap.ramBase - 2))), // only the first half is missing
        (last("c.jr a5"), end - 2, None) // a jump back: what follows is not executed
      )
      val (image, _) = assembled(T3.frame("          li    a1, 0" + cases.zipWithIndex.map { case ((word, to, _), i) =>
        f"""
          li    t0, 0x${end - 4}%x
          li    t1, 0x${word & 0xffffffffL}%x
          sw    t1, 0(t0)
          fence.i
          la    t4, next$i
          mv    a5, t4
          li    t0, 0x$to%x
          jalr  zero, 0(t0)
          $never, 0
        next$i:"""
      }.mkString))
      val ran = run(image)
      assert(
        ran.traps.map(r => (r.pc, r.inst, r.trap.get)) ==
          cases.flatMap(_._3).map { case (pc, tval) => (pc, 0L, Trap(Trap.InstAccessFault, tval)) }
      )
      assert(ran.reg("a1") == 1 + 100, "the last instruction of the RAM executes")
    },
    "mret to the middle of a word" -> { run =>
      val (image, s) = assembled(T3.frame(s"""
          la    t0, one
          csrw  mepc, t0
          mret
          $never
        one: ${short("c.li a1 7")}
          la    t0, two
          csrw  mepc, t0
          mret
          $never
        two: ${across("addi a2, zero, 9")}
          $nop
      """))
      val ran = run(image)
      assert(ran.traps.isEmpty && ran.reg("a1") == 7 && ran.reg("a2") == 9)
      assert(ran.trace.filter(_.inst == AsmX.fixed("mret")).map(_.nextPc) == Seq(s("one"), s("two")))
    },
    "fence.i after a store to the other half of its last word" -> { run =>
      val (before, after) = (AsmX("addi a2, zero, 0x111").head, AsmX("addi a2, zero, 0x222").head)
      val (image, s)      = assembled(T3.frame(s"""
          la    a4, one
          li    a5, ${halfOf("c.li a1 2")}
          $nop
          ${across("sh a5, 0(a4)")}
          ${across("fence.i")}
        one: ${short("c.li a1 1")}
          la    a4, two
          li    a5, ${after & 0xffff}
          li    a6, ${after >>> 16}
          sh    a6, 2(a4)
          $nop
          ${across("sh a5, 0(a4)")}
          ${across("fence.i")}
        two: ${halves(before)}
          $nop
      """))
      val ran = run(image)
      assert(ran.traps.isEmpty && ran.reg("a1") == 2 && ran.reg("a2") == 0x222, "the instructions that were stored")
      // the test means something only if that word, with the old half, was there when the fence.i left ID
      for ((label, old) <- Seq("one" -> halfOf("c.li a1 1").toLong, "two" -> (before & 0xffff)))
        assert(
          ran.aligner.exists(a => a.fencei && a.pc == s(label) - 4 && a.left && a.word && a.upper == old),
          s"$label: the old half"
        )
    },
    "jumps and branches over every stretch of the wrong path" -> { run =>
      // n 16-bit instructions after the jump, then one across two words or not; the target is in either half
      val cases      = for (jump <- Seq("beq", "jalr", "c.jr"); n <- 0 to 7; half <- Seq(0, 2)) yield (jump, n, half)
      val (image, _) = assembled(T3.frame("          li    a1, 0\n          li    a3, 0" + cases.zipWithIndex.map {
        case ((jump, n, half), i) =>
          val (before, size) = jump match {
            case "beq"  => (s"beq   zero, zero, to$i", 0)
            case "jalr" => (s"la    a5, to$i\n          jalr  zero, 0(a5)", 0)
            case _      => (s"la    a5, to$i\n          ${short("c.jr a5")}", 2)
          }
          val path = size + 2 * n + 4 // bytes from a word address up to the end of the wrong path
          val fill = (half - path % 4 + 4) % 4
          s"""
          $before
          ${(Seq.fill(n)(nop) :+ across("addi a3, a3, 1") :+ (if (fill == 0) "" else never)).mkString("\n          ")}
        to$i: ${across("addi a1, a1, 1")}
          ${if (half == 2) nop else ""}"""
      }.mkString))
      val ran = run(image)
      assert(ran.traps.isEmpty && ran.reg("a1") == cases.size && ran.reg("a3") == 0)
    }
  )

  private val blocks = 10

  /** A timer interrupt `delay` cycles after the program reads `mtime`, in a stretch of jumps to 32-bit
    * instructions that start in the middle of a word. The handler counts in `s4`.
    */
  private def timed(delay: Int): (MemImage, Map[String, Long]) = assembled(f"""
      la    t0, handler
      csrw  mtvec, t0
      li    s4, 0
      li    a1, 0
      li    a2, 0
      li    t1, 0x80
      csrw  mie, t1
      csrsi mstatus, 8
${T3.armTimer(delay)}
${(0 until blocks)
      .map(i => s"""
      ${short("c.j 6")}
      $never
      $never
    to$i: ${across("addi a1, a1, 1")}
      ${short("c.addi a2 1")}""")
      .mkString}
      li    t0, 0x${T3.exitAddr}%x
      sw    zero, 0(t0)
    1:
      j     1b
    handler:
      addi  s4, s4, 1
      li    t5, 0x${T3.mtimecmpAddr}%x
      li    t6, -1
      sw    t6, 0(t5)
      sw    t6, 4(t5)
      mret
  """)

  /** Runs [[timed]] with the interrupt in every cycle of the stretch. */
  def interrupts(run: MemImage => Ran): Landed = {
    var phases           = Map.empty[Phase, Int].withDefaultValue(0)
    var (on, alone, all) = (0, 0, 0)
    for (delay <- 0 until 120) {
      val (image, s) = timed(delay)
      val ran        = run(image)
      assert(ran.reg("a1") == blocks && ran.reg("a2") == blocks, s"delay $delay: each instruction once")
      assert(ran.traps.size <= 1 && ran.reg("s4") == ran.traps.size, s"delay $delay: one interrupt at most")
      for (t <- ran.traps; across = (0 until blocks).map(i => s(s"to$i")).toSet) {
        assert(t.trap.get.interrupt, t)
        val a = ran.aligner(ran.cycles.indexWhere(_.exists(_.trap.isDefined)))
        assert(a.redirect, "a trap redirects the fetch")
        all += 1
        if (across(a.pc)) phases = phases.updated(Phase(a.left, a.word), phases(Phase(a.left, a.word)) + 1)
        // on an instruction across two words, in the pipeline or still being fetched
        if (across(t.pc)) on += 1
        if (across(t.pc) && a.pc == t.pc && !(a.left && a.word)) alone += 1
      }
    }
    assert(all > 30 && on > 10, s"$all interrupts, $on of them before an instruction across two words")
    Landed(phases, alone)
  }
}
