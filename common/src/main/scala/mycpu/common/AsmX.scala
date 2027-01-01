// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.common

import riscv.{Asm, Inst, Program, Reg, Rv32i}

/** The CSR addresses this repository knows by name (T3-01), for `AsmX` and the disassembler. */
object Csr {
  val Mvendorid     = 0xf11
  val Marchid       = 0xf12
  val Mimpid        = 0xf13
  val Mhartid       = 0xf14
  val Mconfigptr    = 0xf15
  val Mstatus       = 0x300
  val Misa          = 0x301
  val Mie           = 0x304
  val Mtvec         = 0x305
  val Mstatush      = 0x310
  val Mcountinhibit = 0x320
  val Mscratch      = 0x340
  val Mepc          = 0x341
  val Mcause        = 0x342
  val Mtval         = 0x343
  val Mip           = 0x344
  val Mcycle        = 0xb00
  val Minstret      = 0xb02
  val Mcycleh       = 0xb80
  val Minstreth     = 0xb82
  val Cycle         = 0xc00
  val Time          = 0xc01
  val Instret       = 0xc02
  val Cycleh        = 0xc80
  val Timeh         = 0xc81
  val Instreth      = 0xc82

  /** `mhpmcounter<n>` (3 to 31), its high half, and `mhpmevent<n>`. */
  def mhpmcounter(n: Int): Int  = 0xb00 + n
  def mhpmcounterh(n: Int): Int = 0xb80 + n
  def mhpmevent(n: Int): Int    = 0x320 + n

  /** name -> address, for every CSR above and the hpm counters and events. */
  val byName: Map[String, Int] = Map(
    "mvendorid"     -> Mvendorid,
    "marchid"       -> Marchid,
    "mimpid"        -> Mimpid,
    "mhartid"       -> Mhartid,
    "mconfigptr"    -> Mconfigptr,
    "mstatus"       -> Mstatus,
    "misa"          -> Misa,
    "mie"           -> Mie,
    "mtvec"         -> Mtvec,
    "mstatush"      -> Mstatush,
    "mcountinhibit" -> Mcountinhibit,
    "mscratch"      -> Mscratch,
    "mepc"          -> Mepc,
    "mcause"        -> Mcause,
    "mtval"         -> Mtval,
    "mip"           -> Mip,
    "mcycle"        -> Mcycle,
    "minstret"      -> Minstret,
    "mcycleh"       -> Mcycleh,
    "minstreth"     -> Minstreth,
    "cycle"         -> Cycle,
    "time"          -> Time,
    "instret"       -> Instret,
    "cycleh"        -> Cycleh,
    "timeh"         -> Timeh,
    "instreth"      -> Instreth
  ) ++ (3 to 31).flatMap { n =>
    Seq(
      s"mhpmcounter$n"    -> mhpmcounter(n),
      s"mhpmcounter${n}h" -> mhpmcounterh(n),
      s"mhpmevent$n"      -> mhpmevent(n),
      s"hpmcounter$n"     -> (0xc00 + n),
      s"hpmcounter${n}h"  -> (0xc80 + n)
    )
  }

  /** address -> name. */
  val names: Map[Int, String] = byName.map(_.swap)

  /** The name of CSR `addr`, or its address in hex. */
  def name(addr: Int): String = names.getOrElse(addr, f"0x$addr%03x")
}

/** A 16-bit instruction (docs/rvc/rules.md).
  *   - `cext`: the first value of `CEXT` whose core executes it;
  *   - `ops`: what it does, as 32-bit instructions. One for Zca and Zcb; for Zcmp its
  *     micro-operations, in order;
  *   - `args`: its operands as text. A jump or branch leaves out its offset, which is `ops.head.imm`.
  */
case class Inst16(name: String, args: Seq[String], cext: Cext, ops: Seq[Inst]) {

  /** Whether it is a `cm.*` instruction, which retires as a sequence of micro-operations. */
  def sequence: Boolean = cext == Cext.Zcmp

  /** Whether a core with `core` executes it; else it is an illegal instruction there. */
  def executes(core: Cext): Boolean = cext match {
    case Cext.Zcmp => core.zcmp
    case Cext.Zcb  => core.zcb
    case _         => core.c
  }
}

/** The instructions this repository adds to the bootcamp's RV32I assembler (`riscv.Asm`, which
  * cannot be extended): the M extension, Zicsr, `mret`, `wfi` and `fence.i`. `AsmX` rewrites each
  * of them into a `.word` and passes the rest of the source to `riscv.Asm` unchanged, so labels,
  * directives and RV32I pseudo-instructions work as there. It also reads the Zicsr
  * pseudo-instructions `csrr`, `csrw`, `csrs`, `csrc`, `csrwi`, `csrsi`, `csrci` and
  * `rdcycle[h]`, `rdtime[h]`, `rdinstret[h]`. A CSR operand is a name ([[Csr.byName]]) or a number;
  * a `uimm` operand is a number from 0 to 31; M operands are registers. A label in front of a
  * rewritten instruction is kept. Rewritten instructions are data to `riscv.Asm`, so `Asm.padded`
  * would not pad after them, and `AsmX` offers no padded form.
  */
object AsmX {
  private val mOps = Seq("mul", "mulh", "mulhsu", "mulhu", "div", "divu", "rem", "remu")

  /** The CSR instructions and their funct3. */
  private val csrOps = Map("csrrw" -> 1, "csrrs" -> 2, "csrrc" -> 3, "csrrwi" -> 5, "csrrsi" -> 6, "csrrci" -> 7)

  /** The fixed words: `mret`, `wfi` and `fence.i` (with zero operands). */
  val fixed: Map[String, Long] = Map("mret" -> 0x30200073L, "wfi" -> 0x10500073L, "fence.i" -> 0x0000100fL)

  /** Whether `name` is an M instruction. */
  def isM(name: String): Boolean = mOps.contains(name)

  /** Whether `name` is a CSR instruction (`csrrw` ... `csrrci`). */
  def isCsr(name: String): Boolean = csrOps.contains(name)

  /** The word of M instruction `name` (`mul` ... `remu`). */
  def encodeM(name: String, rd: Int, rs1: Int, rs2: Int): Long = {
    val f3 = mOps.indexOf(name)
    require(f3 >= 0, s"not an M instruction: $name")
    for (r <- Seq(rd, rs1, rs2)) require(r >= 0 && r < 32, s"$name: there is no register x$r")
    (1L << 25) | (rs2.toLong << 20) | (rs1.toLong << 15) | (f3.toLong << 12) | (rd.toLong << 7) | 0x33
  }

  /** The word of CSR instruction `name`; `src` is rs1, or the `uimm` of the immediate forms. */
  def encodeCsr(name: String, rd: Int, csr: Int, src: Int): Long = {
    val f3 = csrOps.getOrElse(name, throw new IllegalArgumentException(s"not a CSR instruction: $name"))
    require(csr >= 0 && csr < 4096, s"$name: CSR address $csr out of range")
    require(rd >= 0 && rd < 32 && src >= 0 && src < 32, s"$name: operand out of range")
    (csr.toLong << 20) | (src.toLong << 15) | (f3.toLong << 12) | (rd.toLong << 7) | 0x73
  }

  private def bits(w: Long, hi: Int, lo: Int): Int = ((w >>> lo) & ((1L << (hi - lo + 1)) - 1)).toInt

  /** The instruction of `word` among those `AsmX` adds, or None. An M instruction has its
    * registers in `rd`, `rs1` and `rs2`; a CSR instruction has the CSR address in `imm` and rs1 (or
    * `uimm`) in `rs1`; `mret`, `wfi` and `fence.i` have no operands (`fence.i` ignores its fields,
    * as `fence` does).
    */
  def decodeExt(word: Long): Option[Inst] = {
    val w  = word & 0xffffffffL
    val f3 = bits(w, 14, 12)
    val rd = bits(w, 11, 7)
    bits(w, 6, 0) match {
      case 0x33 if bits(w, 31, 25) == 1 => Some(Inst(mOps(f3), rd, bits(w, 19, 15), bits(w, 24, 20)))
      case 0x73 if f3 != 0 && f3 != 4   =>
        Some(Inst(csrOps.find(_._2 == f3).get._1, rd, bits(w, 19, 15), imm = bits(w, 31, 20)))
      case 0x73 if w == fixed("mret") => Some(Inst("mret"))
      case 0x73 if w == fixed("wfi")  => Some(Inst("wfi"))
      case 0x0f if f3 == 1            => Some(Inst("fence.i"))
      case _                          => None
    }
  }

  /** `word` decoded as RV32I or as one of the instructions `AsmX` adds; None if it is neither. */
  def decode(word: Long): Option[Inst] = decodeExt(word).orElse(Rv32i.decode(word))

  /** `word` as assembly, as `Rv32i.disassemble` shows it, with the added instructions too. */
  def disassemble(word: Long, pc: Long = 0): String = decodeExt(word) match {
    case None                   => Rv32i.disassemble(word, pc)
    case Some(i) if isM(i.name) => s"${i.name} ${Reg.names(i.rd)}, ${Reg.names(i.rs1)}, ${Reg.names(i.rs2)}"
    case Some(i) if i.name.endsWith("i") && isCsr(i.name) =>
      s"${i.name} ${Reg.names(i.rd)}, ${Csr.name(i.imm)}, ${i.rs1}"
    case Some(i) if isCsr(i.name) => s"${i.name} ${Reg.names(i.rd)}, ${Csr.name(i.imm)}, ${Reg.names(i.rs1)}"
    case Some(i)                  => i.name
  }

  // ---- 16-bit instructions (docs/rvc/rules.md)

  /** Whether `half` is a 16-bit instruction, and not the first half of a 32-bit one. */
  def is16(half: Long): Boolean = (half & 3) != 3

  /** The word of `i`, an instruction of RV32I or M. */
  def encode(i: Inst): Long = if (isM(i.name)) encodeM(i.name, i.rd, i.rs1, i.rs2) else Rv32i.encode(i)

  /** The x-number of `s<n>`, for n from 0 to 11. */
  private def savedReg(n: Int): Int = if (n < 2) 8 + n else 16 + n

  /** The 16-bit instruction `half`, or None if no `CEXT` executes it: reserved, custom, illegal, one
    * that needs Zbb, or the first half of a 32-bit instruction.
    */
  def decode16(half: Long): Option[Inst16] = {
    val h                   = (half & 0xffff).toInt
    def f(hi: Int, lo: Int) = bits(h, hi, lo)
    def b(n: Int)           = bits(h, n, n)
    def r(n: Int)           = Reg.names(n)

    val rd   = f(11, 7)    // also rs1
    val rs2  = f(6, 2)
    val rdP  = 8 + f(9, 7) // rd' or rs1' (x8 to x15)
    val rs2P = 8 + f(4, 2) // rs2', or rd' of a load
    val imm6 = Rv32i.signExtend(b(12) << 5 | rs2, 6)

    def make(cext: Cext, name: String, args: Seq[Any], op: Inst) =
      Some(Inst16(name, args.map(_.toString), cext, Seq(op)))
    def zca(name: String, args: Any*)(op: Inst) = make(Cext.C, name, args, op)
    def zcb(name: String, args: Any*)(op: Inst) = make(Cext.Zcb, name, args, op)
    // a load or store of rs2P at rs1' + uimm
    def memory(cext: Cext, op: String, uimm: Int) = {
      val inst =
        if (op.startsWith("s")) Inst(op, rs1 = rdP, rs2 = rs2P, imm = uimm) else Inst(op, rs2P, rdP, imm = uimm)
      make(cext, s"c.$op", Seq(r(rs2P), s"$uimm(${r(rdP)})"), inst)
    }
    def word = b(5) << 6 | f(12, 10) << 3 | b(6) << 2 // the offset of c.lw and c.sw
    def byte = b(5) << 1 | b(6)                       // of c.lbu and c.sb
    def jump = Rv32i.signExtend(
      b(12) << 11 | b(8) << 10 | f(10, 9) << 8 | b(6) << 7 | b(7) << 6 | b(2) << 5 | b(11) << 4 | f(5, 3) << 1,
      12
    )
    def branch = Rv32i.signExtend(b(12) << 8 | f(6, 5) << 6 | b(2) << 5 | f(11, 10) << 3 | f(4, 3) << 1, 9)

    // a shift by immediate of register d; shamt[5] = 1 is custom, and shamt 0 is a hint
    def shift(op: String, d: Int) =
      if (b(12) == 1) None
      else if (rs2 == 0) zca(s"c.${op}64", r(d))(Inst(op, d, d))
      else zca(s"c.$op", r(d), s"0x${rs2.toHexString}")(Inst(op, d, d, imm = rs2))

    (f(1, 0), f(15, 13)) match {
      case (0, 0) =>
        val uimm = f(10, 7) << 6 | f(12, 11) << 4 | b(5) << 3 | b(6) << 2
        if (uimm == 0) None else zca("c.addi4spn", r(rs2P), "sp", uimm)(Inst("addi", rs2P, 2, imm = uimm))
      case (0, 2) => memory(Cext.C, "lw", word)
      case (0, 6) => memory(Cext.C, "sw", word)
      case (0, 4) =>
        f(12, 10) match {
          case 0              => memory(Cext.Zcb, "lbu", byte)
          case 1 if b(6) == 0 => memory(Cext.Zcb, "lhu", b(5) << 1)
          case 1              => memory(Cext.Zcb, "lh", b(5) << 1)
          case 2              => memory(Cext.Zcb, "sb", byte)
          case 3 if b(6) == 0 => memory(Cext.Zcb, "sh", b(5) << 1)
          case _              => None
        }

      case (1, 0) if rd == 0 && imm6 == 0 => zca("c.nop")(Inst("addi"))
      case (1, 0) if rd == 0              => zca("c.nop", imm6)(Inst("addi", imm = imm6))
      case (1, 0)                         => zca("c.addi", r(rd), imm6)(Inst("addi", rd, rd, imm = imm6))
      case (1, 1)                         => zca("c.jal")(Inst("jal", 1, imm = jump))
      case (1, 2)                         => zca("c.li", r(rd), imm6)(Inst("addi", rd, imm = imm6))
      case (1, 3) if imm6 == 0            => None
      case (1, 3) if rd == 2              =>
        val imm = Rv32i.signExtend(b(12) << 9 | f(4, 3) << 7 | b(5) << 6 | b(2) << 5 | b(6) << 4, 10)
        zca("c.addi16sp", "sp", imm)(Inst("addi", 2, 2, imm = imm))
      case (1, 3) => zca("c.lui", r(rd), s"0x${(imm6 & 0xfffff).toHexString}")(Inst("lui", rd, imm = imm6 << 12))
      case (1, 4) =>
        def alu(op: String) = zca(s"c.$op", r(rdP), r(rs2P))(Inst(op, rdP, rdP, rs2P))
        (f(11, 10), b(12), f(6, 5)) match {
          case (0, _, _) => shift("srli", rdP)
          case (1, _, _) => shift("srai", rdP)
          case (2, _, _) => zca("c.andi", r(rdP), imm6)(Inst("andi", rdP, rdP, imm = imm6))
          case (3, 0, 0) => alu("sub")
          case (3, 0, 1) => alu("xor")
          case (3, 0, 2) => alu("or")
          case (3, 0, 3) => alu("and")
          case (3, 1, 2) => zcb("c.mul", r(rdP), r(rs2P))(Inst("mul", rdP, rdP, rs2P))
          case (3, 1, 3) =>
            f(4, 2) match {
              case 0 => zcb("c.zext.b", r(rdP))(Inst("andi", rdP, rdP, imm = 255))
              case 5 => zcb("c.not", r(rdP))(Inst("xori", rdP, rdP, imm = -1))
              case _ => None // three need Zbb, c.zext.w is RV64, two are reserved
            }
          case _ => None // c.subw and c.addw are RV64
        }
      case (1, 5) => zca("c.j")(Inst("jal", imm = jump))
      case (1, 6) => zca("c.beqz", r(rdP))(Inst("beq", rs1 = rdP, imm = branch))
      case (1, 7) => zca("c.bnez", r(rdP))(Inst("bne", rs1 = rdP, imm = branch))

      case (2, 0)            => shift("slli", rd)
      case (2, 2) if rd != 0 =>
        val uimm = f(3, 2) << 6 | b(12) << 5 | f(6, 4) << 2
        zca("c.lwsp", r(rd), s"$uimm(sp)")(Inst("lw", rd, 2, imm = uimm))
      case (2, 4) =>
        (b(12), rd, rs2) match {
          case (0, 0, 0) => None
          case (0, _, 0) => zca("c.jr", r(rd))(Inst("jalr", 0, rd))
          case (0, _, _) => zca("c.mv", r(rd), r(rs2))(Inst("add", rd, 0, rs2))
          case (1, 0, 0) => zca("c.ebreak")(Inst("ebreak"))
          case (1, _, 0) => zca("c.jalr", r(rd))(Inst("jalr", 1, rd))
          case _         => zca("c.add", r(rd), r(rs2))(Inst("add", rd, rd, rs2))
        }
      case (2, 5) => decodeZcmp(h)
      case (2, 6) =>
        val uimm = f(8, 7) << 6 | f(12, 9) << 2
        zca("c.swsp", r(rs2), s"$uimm(sp)")(Inst("sw", rs1 = 2, rs2 = rs2, imm = uimm))
      case _ => None // floating-point loads and stores, c.lwsp to x0, and long
    }
  }

  /** The `cm.*` instruction `h`, with its micro-operations by rules Z1 to Z8. */
  private def decodeZcmp(h: Int): Option[Inst16] = {
    def move(name: String)(ops: (Int, Int) => Seq[Inst]) = {
      val (r1, r2) = (savedReg(bits(h, 9, 7)), savedReg(bits(h, 4, 2)))
      Some(Inst16(name, Seq(Reg.names(r1), Reg.names(r2)), Cext.Zcmp, ops(r1, r2)))
    }
    def copy(rd: Int, rs1: Int) = Inst("addi", rd, rs1)
    def frame(name: String)     = {
      val rlist = bits(h, 7, 4)
      if (rlist < 4) None
      else {
        val saved  = if (rlist == 15) 12 else rlist - 4 // how many s registers
        val adjust = (4 * (saved + 1) + 15) / 16 * 16 + 16 * bits(h, 3, 2)
        // the s registers from the highest down, then ra, each 4 bytes below the one before it
        val slots = ((saved - 1 to 0 by -1).map(savedReg) :+ 1).zipWithIndex.map { case (r, i) => (r, -4 * (i + 1)) }
        val ops   =
          if (name == "cm.push")
            slots.map { case (r, at) => Inst("sw", rs1 = 2, rs2 = r, imm = at) } :+ Inst("addi", 2, 2, imm = -adjust)
          else {
            val loads = (slots.last +: slots.init).map { case (r, at) => Inst("lw", r, 2, imm = adjust + at) }
            val zero  = if (name == "cm.popretz") Seq(Inst("addi", 10)) else Nil
            val ret   = if (name == "cm.pop") Nil else Seq(Inst("jalr", 0, 1))
            (loads :+ Inst("addi", 2, 2, imm = adjust)) ++ zero ++ ret
          }
        val list = saved match {
          case 0 => "{ra}"
          case 1 => "{ra, s0}"
          case n => s"{ra, s0-s${n - 1}}"
        }
        Some(Inst16(name, Seq(list, (if (name == "cm.push") -adjust else adjust).toString), Cext.Zcmp, ops))
      }
    }
    (bits(h, 12, 8), bits(h, 6, 5)) match {
      case (0x18, _)                                               => frame("cm.push")
      case (0x1a, _)                                               => frame("cm.pop")
      case (0x1c, _)                                               => frame("cm.popretz")
      case (0x1e, _)                                               => frame("cm.popret")
      case (k, 1) if k >> 2 == 3 && bits(h, 9, 7) != bits(h, 4, 2) =>
        move("cm.mvsa01")((r1, r2) => Seq(copy(r1, 10), copy(r2, 11)))
      case (k, 3) if k >> 2 == 3 => move("cm.mva01s")((r1, r2) => Seq(copy(10, r1), copy(11, r2)))
      case _                     => None
    }
  }

  /** `half` as assembly, as `objdump -M no-aliases` shows it but for `c.nop`, with the target of a
    * jump computed from `pc`. A halfword that [[decode16]] does not know shows as `.2byte`.
    */
  def disassemble16(half: Long, pc: Long = 0): String = decode16(half).fold(f".2byte 0x${half & 0xffff}%04x") { i =>
    val target = i.ops match {
      case Seq(op) if Seq("jal", "beq", "bne").contains(op.name) => Seq(f"0x${(pc + op.imm) & 0xffffffffL}%x")
      case _                                                     => Nil
    }
    s"${i.name} ${(i.args ++ target).mkString(", ")}".trim
  }

  /** The memory image of `source` assembled for `base` (see `riscv.Asm`). */
  def apply(source: String, base: Long = MemMap.ramBase): Seq[Long] = assemble(source, base).words

  /** `source` assembled for `base`, with the added instructions rewritten first. */
  def assemble(source: String, base: Long = MemMap.ramBase): Program = Asm.assemble(rewrite(source), base)

  /** `source` with every added instruction replaced by a `.word` of its encoding. */
  def rewrite(source: String): String =
    source.linesIterator.zipWithIndex
      .map { case (line, n) =>
        try rewriteLine(line)
        catch {
          case e: IllegalArgumentException =>
            throw new IllegalArgumentException(s"line ${n + 1}: ${e.getMessage}: $line", e)
        }
      }
      .mkString("", "\n", "\n")

  private val labelDef = """\s*([A-Za-z_.$][\w.$]*|\d+)\s*:(.*)""".r

  /** The statements of a line and its comment, split as `riscv.Asm` splits them: `;` separates,
    * `#` starts a comment, both outside strings and character literals.
    */
  private def split(line: String): (Seq[String], String) = {
    val out         = scala.collection.mutable.ListBuffer[String]()
    var quote: Char = 0
    var start       = 0
    var i           = 0
    while (i < line.length && !(quote == 0 && line(i) == '#')) {
      val c = line(i)
      if (quote != 0) { if (c == '\\') i += 1 else if (c == quote) quote = 0 }
      else if (c == '"' || c == '\'') quote = c
      else if (c == ';') { out += line.substring(start, i); start = i + 1 }
      i += 1
    }
    out += line.substring(start, i.min(line.length))
    (out.toSeq, line.substring(i.min(line.length)))
  }

  private def rewriteLine(line: String): String = {
    val (stmts, comment) = split(line)
    val rewritten        = stmts.map(rewriteStatement)
    if (rewritten == stmts) line else rewritten.mkString(";") + comment
  }

  private def rewriteStatement(stmt: String): String = stmt match {
    case labelDef(label, rest) =>
      val r = rewriteStatement(rest)
      if (r == rest) stmt else s"$label: $r"
    case _ =>
      val text = stmt.trim
      val op   = text.takeWhile(c => !c.isWhitespace).toLowerCase
      val args = text.drop(op.length).split(",").map(_.trim).filter(_.nonEmpty).toList
      word(op, args).fold(stmt)(w => f"  .word 0x$w%08x")
  }

  /** The value of a decimal, `0x` or `0b` literal, as a `Long`: operands are range-checked before
    * they are narrowed, so an oversized one is an error and not another value.
    */
  private def number(s: String): Long = {
    val t   = s.trim.toLowerCase
    val neg = t.startsWith("-")
    val u   = t.stripPrefix("-")
    val v   =
      try {
        // parseLong takes a sign of its own, which may only stand before the whole literal
        val prefixed = u.startsWith("0x") || u.startsWith("0b")
        val digits   = if (prefixed) u.drop(2) else u
        if (digits.startsWith("-") || digits.startsWith("+")) throw new NumberFormatException
        if (prefixed) java.lang.Long.parseLong(digits, if (u(1) == 'x') 16 else 2)
        else java.lang.Long.parseLong(digits)
      } catch { case _: NumberFormatException => throw new IllegalArgumentException(s"not a number: $s") }
    if (neg) -v else v
  }

  /** The number `s`, which must be from 0 to `max`. */
  private def ranged(s: String, max: Int, what: String): Int = {
    val v = number(s)
    require(v >= 0 && v <= max, s"$what $s out of range (0 to $max)")
    v.toInt
  }

  private def csr(s: String): Int  = Csr.byName.getOrElse(s.toLowerCase, ranged(s, 0xfff, "CSR address"))
  private def uimm(s: String): Int = ranged(s, 31, "uimm")

  /** The word of CSR instruction `op` (`csrrw`, `csrrs` or `csrrc`), in its immediate form if
    * `imm` or if `src` is not a register.
    */
  private def csrOp(op: String, rd: Int, c: String, src: String, imm: Boolean): Long =
    if (Reg.isReg(src) && !imm) encodeCsr(op, rd, csr(c), Reg(src))
    else {
      require(imm || src.headOption.exists(ch => ch.isDigit || ch == '-'), s"$src is neither a register nor a number")
      encodeCsr(op + "i", rd, csr(c), uimm(src))
    }

  /** The word of statement `op args` if it is an added instruction or pseudo-instruction. */
  private def word(op: String, args: List[String]): Option[Long] = {
    def r(s: String) = Reg(s)
    def need(n: Int) = require(args.size == n, s"$op takes $n operands")
    val counters     = Map("rdcycle" -> Csr.Cycle, "rdtime" -> Csr.Time, "rdinstret" -> Csr.Instret)
    op match {
      case _ if isM(op) => need(3); Some(encodeM(op, r(args(0)), r(args(1)), r(args(2))))
      // as GNU as does, a register form with a number as its source is the immediate form
      case _ if isCsr(op) => need(3); Some(csrOp(op.stripSuffix("i"), r(args(0)), args(1), args(2), op.endsWith("i")))
      case _ if fixed.contains(op) => need(0); fixed.get(op)
      case "csrr"                  => need(2); Some(encodeCsr("csrrs", r(args(0)), csr(args(1)), 0))
      case "csrw" | "csrs" | "csrc" | "csrwi" | "csrsi" | "csrci" =>
        need(2); Some(csrOp("csrr" + op(3), 0, args(0), args(1), op.endsWith("i")))
      case _ if counters.contains(op.stripSuffix("h")) =>
        need(1)
        val base = counters(op.stripSuffix("h"))
        Some(encodeCsr("csrrs", r(args(0)), if (op.endsWith("h")) base + 0x80 else base, 0))
      case _ => None
    }
  }
}
