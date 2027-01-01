// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.common

import riscv.{Format, Inst, Reg, Rv32i}

/** Makes a random program of 32-bit instructions ([[RandomProgramX]]) one with 16-bit instructions.
  *
  * The program is first assembled with every instruction in 32 bits. Then each instruction that has
  * a 16-bit form with its current offset gets it, and the addresses are computed again, until no
  * other one changes: code only gets shorter, so a jump that fits keeps fitting.
  *
  * What has an address in it is found by its form, so the source must keep these rules:
  *   - `auipc` writes `s10` or `s11` only as the first half of a pair: the next instruction adds the
  *     low part (`la`, or `jalr` with `%pcrel_lo`). Any other `auipc` keeps its immediate;
  *   - a 16-bit instruction that the source asks for itself is a [[placeholder]];
  *   - the data come last, after a `.data` line, and begin with the label `data`.
  */
object Compress {

  /** The word that stands for the 16-bit instruction `half` in the source: no instruction of the
    * core (opcode custom-0).
    */
  def placeholder(half: Long): Long = (half & 0xffff) << 16 | 0x000b

  /** The word of each 32-bit instruction with a 16-bit form for `cext`, and that form (the lowest). */
  private val forms                                = scala.collection.concurrent.TrieMap.empty[Cext, Map[Long, Long]]
  private def formsOf(cext: Cext): Map[Long, Long] = forms.getOrElseUpdate(
    cext, {
      val pairs = for {
        half <- 0xffffL to 0L by -1L
        i    <- AsmX.decode16(half)
        if i.executes(cext) && !i.sequence
      } yield AsmX.encode(i.ops.head) -> half
      pairs.toMap // the last one of a word stays
    }
  )

  /** The registers whose `auipc` begins a pair. */
  private val paired = Seq("s10", "s11").map(Reg(_))

  /** Whether `i` is a jump or a branch to an address relative to its own. */
  private def relative(i: Inst): Boolean =
    i.name == "jal" || Rv32i.encodings.get(i.name).exists(_.format == Format.B)

  /** An instruction at `at` in the 32-bit program: its word, and the address in it if there is one
    * (`low`: it is the second half of a pair, whose `auipc` is the instruction before).
    */
  private case class Item(at: Long, word: Long, target: Option[Long] = None, low: Boolean = false) {
    val half: Option[Long] = Option.when((word & 0xffff) == 0x000b)(word >>> 16)
  }

  private def items(base: Long, text: Seq[Long]): IndexedSeq[Item] = {
    val insts                 = text.map(AsmX.decode).toIndexedSeq
    def pair(k: Int): Boolean = insts(k).exists(i => i.name == "auipc" && paired.contains(i.rd))
    def address(k: Int)       = (base + 4L * k + insts(k).get.imm + insts(k + 1).get.imm) & 0xffffffffL
    text.indices.map { k =>
      val at = base + 4L * k
      insts(k) match {
        case Some(_) if pair(k)              => Item(at, text(k), Some(address(k)))
        case Some(_) if k > 0 && pair(k - 1) => Item(at, text(k), Some(address(k - 1)), low = true)
        case Some(i) if relative(i)          => Item(at, text(k), Some(at + i.imm))
        case _                               => Item(at, text(k))
      }
    }
  }

  /** `source` with the 16-bit instructions of `cext`, as `.word` lines with the instructions in
    * comments, and its data unchanged. The labels `aligned` get a word-aligned address.
    */
  def apply(source: String, cext: Cext, aligned: Seq[String] = Nil): String = {
    require(cext.c, "no compressed instruction without the C extension")
    val program = AsmX.assemble(source)
    val end     = program.symbols("data")
    val code    = items(program.base, program.words.take(((end - program.base) / 4).toInt))
    val align   = aligned.flatMap(program.symbols.get).toSet
    val forms   = formsOf(cext)

    /** The new address of every instruction and of the end, for instructions of these sizes. */
    def layout(short: IndexedSeq[Boolean]): Map[Long, Long] = {
      var pc = program.base
      val at = Map.newBuilder[Long, Long]
      for ((item, s) <- code.zip(short)) {
        if (align(item.at)) pc = (pc + 3) & ~3L
        at += item.at -> pc
        pc += (if (s) 2 else 4)
      }
      (at += end -> ((pc + 3) & ~3L)).result()
    }

    /** The word of `item` with the addresses `to`. */
    def encode(item: Item, to: Map[Long, Long]): Long = item.target.fold(item.word) { target =>
      val i      = AsmX.decode(item.word).get
      val offset = (to(target & ~1L) + (target & 1) - to(if (item.low) item.at - 4 else item.at)).toInt
      val high   = (offset + 0x800) & ~0xfff
      AsmX.encode(i.copy(imm = if (item.low) offset - high else if (i.name == "auipc") high else offset))
    }

    // the halves of a pair stay long: the low part of an offset may change as the code gets shorter
    def form(item: Item, to: Map[Long, Long]): Option[Long] =
      item.half.orElse(if (item.low) None else forms.get(encode(item, to)))

    var short   = code.map(_.half.isDefined)
    var changed = true
    while (changed) {
      val to   = layout(short)
      val next = code.zip(short).map { case (item, s) => s || form(item, to).isDefined }
      changed = next != short
      short = next
    }

    val to     = layout(short)
    val halves = scala.collection.mutable.ArrayBuffer[Long]()
    val notes  = scala.collection.mutable.ArrayBuffer[(Long, String)]() // address, instruction
    def pc     = program.base + 2L * halves.size
    def nop()  = { notes += pc -> "c.nop"; halves += 0x0001 }
    for ((item, s) <- code.zip(short)) {
      while (pc < to(item.at)) nop()
      if (s) {
        val half = form(item, to).getOrElse(throw new IllegalStateException(f"0x$pc%x: the offset does not fit"))
        notes += pc -> AsmX.disassemble16(half, pc)
        halves += half
      } else {
        val word = encode(item, to)
        notes += pc -> AsmX.disassemble(word, pc)
        halves ++= Seq(word & 0xffff, word >>> 16)
      }
    }
    while (pc < to(end)) nop()

    val note  = notes.groupBy(_._1 & ~3L)
    val words = halves.grouped(2).zipWithIndex.map { case (h, k) =>
      val at   = program.base + 4L * k
      val text = note.getOrElse(at, Nil).map { case (a, i) => f"$a%08x $i" }.mkString("; ")
      f"    .word 0x${h(1)}%04x${h(0)}%04x  # $text"
    }
    val (before, data) = source.linesIterator.toSeq.span(_.trim != ".data")
    (before.takeWhile(_.startsWith("#")) ++ words ++ data).mkString("", "\n", "\n")
  }
}
