// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.common

import riscv.RandomProgram

import scala.util.Random

/** Constrained random programs for co-simulation (VER-05): the bootcamp's RV32I programs
  * (`riscv.RandomProgram`, the same program for the same seed and length) with M and CSR
  * instructions added between their slots, assembled with [[AsmX]]. Added instructions never write
  * `s10` or `s11`, so the bootcamp's construction still holds: branches go forward, loads and
  * stores stay in the data area, and the program ends.
  *
  *   - `m`: M instructions, some with an operand set just before to a corner value (0, 1, -1,
  *     `0x8000_0000`, `0x7fff_ffff`), so division by zero and `MIN / -1` occur.
  *   - `csr`: CSR instructions of every form. They write only CSRs whose writes change no control
  *     flow (`mscratch`, `mepc`, `mcause`, `mtval`, `mie`, `mcountinhibit`, `mcycle`, `minstret`,
  *     `mhpmcounter3`, `mhpmevent3`, `misa`, `mip`); others, read-only ones included, are only
  *     read (with rs1 = x0 or uimm = 0, which does not write). `mstatus.MIE` stays 0, so no
  *     interrupt is taken. The program sets `mtvec` first, and its final `ecall` traps to a
  *     handler that writes `mcause - 11` (0 for that `ecall`) to SimCtrl `EXIT`: run it on a model
  *     with SimCtrl ([[Iss.simDevices]]).
  *   - `cext`: 16-bit instructions of these extensions, added between the slots, and in place of
  *     every 32-bit instruction that has a 16-bit form ([[Compress]]). Zcb needs `m`, for `c.mul`.
  *     With Zcmp, `sp` points into the data area and only changes in pairs: a push and a pop of the
  *     same registers, with nothing between them that stores or that a branch can reach. A function
  *     with a push ends with `cm.popret` or `cm.popretz`.
  *
  * Without `m`, `csr` and `cext` the program is the bootcamp's, unchanged, ending with `ecall`.
  */
object RandomProgramX {
  private val writable = (0 to 25) ++ (28 to 31) // as RandomProgram: not s10, not s11
  private val corners  = Seq("0", "1", "-1", "0x80000000", "0x7fffffff")
  private val mOps     = Seq("mul", "mulh", "mulhsu", "mulhu", "div", "divu", "rem", "remu")
  private val written  = Seq(
    "mscratch",
    "mepc",
    "mcause",
    "mtval",
    "mie",
    "mcountinhibit",
    "mcycle",
    "minstret",
    "mhpmcounter3",
    "mhpmevent3",
    "misa",
    "mip"
  )
  private val readOnly = Seq(
    "mstatus",
    "mtvec",
    "mhartid",
    "mvendorid",
    "cycle",
    "instret",
    "time",
    "hpmcounter3",
    "mcycleh",
    "minstreth",
    "mhpmcounter11",
    "mstatush"
  )
  private val slot = """L(\d+):.*""".r

  private val dataSize  = 1024 // the bytes of the data area, as in RandomProgram
  private val memoryOps = Map("lbu" -> 1, "lh" -> 2, "lhu" -> 2, "lw" -> 4, "sb" -> 1, "sh" -> 2, "sw" -> 4)

  /** 16-bit instructions by name: those that compute, and the loads and stores. */
  private case class Pool(compute: Seq[(String, Seq[Long])], memory: Seq[(String, Seq[Long])])

  /** The pool of `cext`, without jumps, branches, `c.ebreak` and `cm.*`, and without the instructions
    * that write `s10` or `s11`, or `sp` with Zcmp.
    */
  private val pools                    = scala.collection.concurrent.TrieMap.empty[Cext, Pool]
  private def poolOf(cext: Cext): Pool = pools.getOrElseUpdate(
    cext, {
      val flow  = Seq("jal", "jalr", "beq", "bne", "ebreak")
      val fixed = Seq(26, 27) ++ Option.when(cext.zcmp)(2)
      val all   = for {
        half <- 0L to 0xffffL
        i    <- AsmX.decode16(half)
        if i.executes(cext) && !i.sequence && !flow.contains(i.ops.head.name) && !fixed.contains(i.ops.head.rd)
      } yield (i, half)
      def named(xs: Seq[(Inst16, Long)]) = xs.groupMap(_._1.name)(_._2).toSeq.sortBy(_._1)
      val (memory, compute)              = all.partition(x => memoryOps.contains(x._1.ops.head.name))
      Pool(named(compute), named(memory))
    }
  )

  /** What `cext` adds between two slots ([[next]]), as lines of 32-bit assembly and of
    * [[Compress.placeholder]]s.
    */
  private class Compressed(rnd: Random, cext: Cext) {
    private val pool                   = poolOf(cext)
    private val writes                 = writable.filter(r => r != 0 && !(cext.zcmp && r == 2))
    private var labels                 = 0
    private def pick[T](xs: Seq[T]): T = xs(rnd.nextInt(xs.size))
    private def some(what: => Seq[String], most: Int): Seq[String] = Seq.fill(rnd.nextInt(most + 1))(what).flatten
    private def label(): String                                    = { labels += 1; s"C$labels" }
    private def half(h: Long): Seq[String]                         = Seq(f".word 0x${Compress.placeholder(h)}%08x")

    def next(): Seq[String] = rnd.nextInt(10) match {
      case 0 | 1              => memory
      case 2 | 3              => jump
      case 4 | 5 if cext.zcmp => stack
      case _                  => compute
    }

    private def compute: Seq[String] = half(pick(pick(pool.compute)._2))

    /** A load or store, after an instruction that points its base register into the data area. */
    private def memory: Seq[String] = {
      val h    = pick(pick(pool.memory)._2)
      val i    = AsmX.decode16(h).get.ops.head
      val last = dataSize - memoryOps(i.name) - i.imm
      if (cext.zcmp && i.rs1 == 2) half(h)
      else s"addi  x${i.rs1}, s11, ${4 * rnd.nextInt(last / 4 + 1)}" +: half(h)
    }

    /** A jump or a branch over a few instructions. */
    private def jump: Seq[String] = {
      val to = label()
      val op = rnd.nextInt(6) match {
        case 0 => Seq(s"j     $to")
        case 1 => Seq(s"jal   $to")
        case 2 => Seq(s"beqz  x${8 + rnd.nextInt(8)}, $to")
        case 3 => Seq(s"bnez  x${8 + rnd.nextInt(8)}, $to")
        case k =>
          val r = s"x${pick(writes)}"
          Seq(s"la    s10, $to", s"mv    $r, s10", s"jalr  ${if (k == 4) "x0" else "ra"}, 0($r)")
      }
      op ++ some(compute, 3) :+ s"$to:"
    }

    /** With Zcmp: what moves `sp` and back, and the two double moves. */
    private def stack: Seq[String] = rnd.nextInt(8) match {
      case 0 | 1 | 2 => frame(0x1a) // cm.pop
      case 3 | 4     =>
        val (function, over) = (label(), label())
        Seq(s"jal   $function", s"j     $over", s"$function:") ++ frame(pick(Seq(0x1c, 0x1e))) :+ s"$over:"
      case 5 | 6 =>
        val (r1, r2) = (rnd.nextInt(8), rnd.nextInt(8))
        // cm.mvsa01 needs two different registers, cm.mva01s does not
        if (r1 != r2 && rnd.nextBoolean()) half(0xac22L | r1 << 7 | r2 << 2) else half(0xac62L | r1 << 7 | r2 << 2)
      case _ =>
        val bytes = 16 * (1 + rnd.nextInt(4))
        s"addi  sp, sp, -$bytes" +: some(inFrame, 3) :+ s"addi  sp, sp, $bytes"
    }

    /** A push and what undoes it (bits 12:8 of `cm.pop`, `cm.popretz` or `cm.popret`) with the same
      * registers and the same bytes, and sometimes another pair inside.
      */
    private def frame(undo: Int, inside: Boolean = false): Seq[String] = {
      val fields = (4 + rnd.nextInt(12)) << 4 | rnd.nextInt(4) << 2 | 2
      half(0xa000L | 0x18 << 8 | fields) ++ some(inFrame, 3) ++
        (if (!inside && rnd.nextInt(4) == 0) frame(0x1a, inside = true) else Nil) ++
        half(0xa000L | undo << 8 | fields)
    }

    /** An instruction between a push and its pop. It stores nothing: the frame is in the data area. */
    private def inFrame: Seq[String] =
      if (rnd.nextInt(4) == 0) half(pick(pool.memory.find(_._1 == "c.lwsp").get._2)) else compute
  }

  private val writesSp = """(\s*(?:L\d+:)?\s*)(\w+)(\s+)x2,(.*)""".r

  /** `line` of the bootcamp's program with `gp` in place of `sp`, if it writes `sp`. */
  private def withoutSp(line: String): String = line match {
    case writesSp(_, op, _, _) if !op.startsWith("b") && !Seq("sb", "sh", "sw").contains(op) =>
      line.replaceAll("\\bx2\\b", "x3")
    case _ => line
  }

  /** The program for `seed`, with `length` slots of the bootcamp's generator. */
  def apply(
      seed: Long,
      m: Boolean = false,
      csr: Boolean = false,
      length: Int = 200,
      cext: Cext = Cext.Off
  ): String = {
    require(m || !cext.zcb, "Zcb has c.mul, which needs m")
    val original = RandomProgram(seed, length)
    if (!m && !csr && !cext.c) return original
    val program                = if (cext.zcmp) original.linesIterator.map(withoutSp).mkString("\n") else original
    val writable               = if (cext.zcmp) this.writable.filter(_ != 2) else this.writable
    val compressed             = Option.when(cext.c)(new Compressed(new Random(seed ^ 0xc0deL), cext))
    val rnd                    = new Random(seed ^ 0x5eed5eedL)
    def pick[T](xs: Seq[T]): T = xs(rnd.nextInt(xs.size))
    def rd                     = s"x${pick(writable)}"
    def rs                     = s"x${rnd.nextInt(32)}"

    def mInstruction: Seq[String] =
      if (rnd.nextInt(3) == 0) { // a corner operand, in a register of its own
        val r      = s"x${pick(writable.filter(_ != 0))}"
        val (a, b) = if (rnd.nextBoolean()) (r, rs) else (rs, r)
        Seq(s"li    $r, ${pick(corners)}", s"${pick(mOps)} $rd, $a, $b")
      } else Seq(s"${pick(mOps)} $rd, $rs, $rs")

    def csrInstruction: String =
      if (rnd.nextInt(3) == 0) { // a read only
        val c = pick(readOnly ++ written)
        rnd.nextInt(4) match {
          case 0 => s"csrrs  $rd, $c, x0"
          case 1 => s"csrrc  $rd, $c, x0"
          case 2 => s"csrrsi $rd, $c, 0"
          case _ => s"csrrci $rd, $c, 0"
        }
      } else {
        val c  = pick(written)
        val op = pick(Seq("csrrw", "csrrs", "csrrc", "csrrwi", "csrrsi", "csrrci"))
        if (op.endsWith("i")) s"$op $rd, $c, ${rnd.nextInt(32)}" else s"$op $rd, $c, $rs"
      }

    val option = if (cext.c) s", cext = $cext" else ""
    val base   = if (cext.c) "s10" else "t0" // see Compress

    // added instructions go just before a slot's label, so they belong to the slot before it and a
    // branch to the label skips them
    val body = program.linesIterator.toSeq.flatMap {
      case line @ slot(n) if n.toInt < length =>
        // sp is set before anything reads it, and stays far enough from both ends of the data area for
        // c.lwsp and for two frames
        val sp    = if (cext.zcmp && n == "0") Seq(s"addi  sp, s11, ${dataSize / 2 + 4 * rnd.nextInt(64)}") else Nil
        val added = sp ++ (if (m && rnd.nextInt(4) == 0) mInstruction else Nil) ++
          (if (csr && rnd.nextInt(4) == 0) Seq(csrInstruction) else Nil) ++
          compressed.toSeq.flatMap(c => Seq.fill(rnd.nextInt(3))(c.next()).flatten)
        added.map("    " + _) :+ line
      case line if csr && line.startsWith(s"L$length:") =>
        Seq(
          line,
          "rpx_trap:",
          "    csrr  t0, mcause",
          "    addi  t0, t0, -11",
          f"    li    t1, 0x${MemMap.simCtrlBase + MemMap.SimCtrl.Exit}%x",
          "    sw    t0, 0(t1)",
          "1:  j     1b"
        )
      case line if csr && line.startsWith("# RandomProgram") =>
        Seq(
          s"# RandomProgramX(seed = $seed, m = $m, csr = $csr$option), from $line",
          s"    la    $base, rpx_trap",
          s"    csrw  mtvec, $base"
        )
      case line if line.startsWith("# RandomProgram") =>
        Seq(s"# RandomProgramX(seed = $seed, m = $m, csr = $csr$option), from $line")
      case line => Seq(line)
    }
    val text = body.mkString("", "\n", "\n")
    if (cext.c) Compress(text, cext, aligned = Seq("rpx_trap")) else text // mtvec needs a word address
  }
}
