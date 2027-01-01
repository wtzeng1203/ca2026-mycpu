// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.pipeline

import mycpu.common.{AsmX, Cext, Csr, Iss, IssRetire, MemImage, MemMap, Trap, Uop}
import mycpu.csrtrap.IssCsr
import org.scalatest.flatspec.AnyFlatSpec
import riscv.{MemAccess, Reg}

/** The golden model with compressed instructions (docs/rvc/rules.md). The expected values are
  * worked out from the manual, not computed from the decode table.
  */
class IssRvcSpec extends AnyFlatSpec {
  private val base       = MemMap.ramBase
  private val compressed = Cext.all.filter(_.c)

  /** 32-bit instructions in assembly. */
  private def asm(source: String): Seq[Long] = AsmX(source)

  /** A T3 model with `cext`, a RAM of `size` bytes, and `halves` in it from `base`. */
  private def ofHalves(cext: Cext, size: Int, halves: Seq[Long]): Iss = {
    val words = halves.grouped(2).map(h => h(0) | h.lift(1).getOrElse(0L) << 16).toSeq
    new Iss(IssCsr.T3.copy(cext = cext), base, size).load(MemImage(words, base))
  }

  /** A T3 model with the instructions of `code`, each of 16 or 32 bits, with nothing between them. */
  private def model(cext: Cext, code: Seq[Long]*): Iss =
    ofHalves(
      cext,
      MemMap.ramBytes,
      code.flatten.flatMap(w => if (AsmX.is16(w)) Seq(w) else Seq(w & 0xffff, w >>> 16))
    )

  private def reg(iss: Iss, name: String): Long = iss.reg(Reg(name))

  // ---- architectural state: rules A1 to A4

  "misa" should "show C when the core has compressed instructions, and ignore writes" in {
    for (cext <- Cext.all) {
      val iss = model(cext, asm("csrr a0, misa; csrw misa, zero; csrr a1, misa"))
      for (_ <- 0 until 3) iss.step()
      val expected = if (cext == Cext.Off) 0x40001100L else 0x40001104L
      assert(reg(iss, "a0") == expected && reg(iss, "a1") == expected, s"CEXT=$cext")
    }
  }

  "mepc" should "keep bit 1 with compressed instructions, and never bit 0" in {
    for (cext <- Cext.all) {
      val iss = model(cext, asm("li a0, -1; csrw mepc, a0; csrr a1, mepc"))
      for (_ <- 0 until 3) iss.step()
      assert(reg(iss, "a1") == (if (cext == Cext.Off) 0xfffffffcL else 0xfffffffeL), s"CEXT=$cext")
    }
  }

  "A jump to an address that is 2 modulo 4" should "trap only without compressed instructions" in {
    // base: jal ra, 6; then a halfword to skip; base + 6: li a0, 7
    val code = Seq(asm("jal ra, 6"), Seq(0x0001L), asm("li a0, 7"))
    val none = model(Cext.Off, code: _*).step()
    assert(none.trap.contains(Trap(Trap.InstMisaligned, base + 6)) && none.rd == 0)
    for (cext <- compressed) {
      val iss  = model(cext, code: _*)
      val jump = iss.step()
      assert(jump.trap.isEmpty && jump.nextPc == base + 6 && reg(iss, "ra") == base + 4, s"CEXT=$cext")
      assert(iss.step().pc == base + 6 && reg(iss, "a0") == 7, s"CEXT=$cext")
    }
  }

  it should "be where mret returns to" in {
    // four instructions, then a halfword to skip at base + 16
    val code = Seq(asm("auipc a0, 0; addi a0, a0, 18; csrw mepc, a0; mret"), Seq(0x0001L), asm("li a1, 9"))
    for (cext <- compressed) {
      val iss = model(cext, code: _*)
      for (_ <- 0 until 4) iss.step()
      assert(iss.pc == base + 18, s"CEXT=$cext")
      iss.step()
      assert(reg(iss, "a1") == 9, s"CEXT=$cext")
    }
  }

  // ---- fetch: rules A6 to A9 and B1 to B3

  "Instructions of 16 and 32 bits" should "follow each other without a gap, also across a word" in {
    for (cext <- compressed) {
      // c.li a0, 5; addi a0, a0, 100 (bytes 2 to 5); c.addi a0, 1; csrr a1, minstret
      val iss   = model(cext, Seq(0x4515L), asm("addi a0, a0, 100"), Seq(0x0505L), asm("csrr a1, minstret"))
      val trace = (0 until 4).map(_ => iss.step())
      assert(trace.map(_.pc - base) == Seq(0, 2, 6, 8) && iss.pc == base + 12, s"CEXT=$cext")
      assert(trace.map(_.inst).take(3) == Seq(0x4515L, 0x06450513L, 0x0505L), "inst has the raw bits")
      assert(reg(iss, "a0") == 106, s"CEXT=$cext")
      assert(reg(iss, "a1") == 3, "each of them retires as one instruction")
      assert(trace(0).toString.contains("c.li a0, 5") && !trace(0).toString.contains("pc <-"), trace(0))
    }
  }

  "A link register" should "get the address after the instruction: pc + 2 or pc + 4" in {
    val skip = Seq(0x0001L)
    for (cext <- compressed) {
      val iss = model(
        cext,
        asm("auipc a0, 0"),     // 0: a0 = base
        Seq(0x2011L),           // 4: c.jal to 8
        skip,                   // 6
        Seq(0x0541L),           // 8: c.addi a0, 16
        Seq(0x9502L),           // 10: c.jalr a0, to 16
        skip ++ skip,           // 12
        asm("jalr ra, -16(a0)") // 16: to 0
      )
      iss.step()
      assert(iss.step().nextPc == base + 8 && reg(iss, "ra") == base + 6, s"c.jal, CEXT=$cext")
      iss.step()
      assert(iss.step().nextPc == base + 16 && reg(iss, "ra") == base + 12, s"c.jalr, CEXT=$cext")
      assert(iss.step().nextPc == base && reg(iss, "ra") == base + 20, s"jalr, CEXT=$cext")
    }
  }

  "A 16-bit encoding that must trap" should "be illegal at its pc, with its 16 bits in mtval" in {
    val always = Seq(0x0000L, 0x6501L, 0x1502L, 0x9c65L) // zero; c.lui with imm 0; c.slli by 32; c.sext.b
    val cases  = Seq(
      Cext.C    -> (always ++ Seq(0x8188L, 0xb842L)), // c.lbu, cm.push
      Cext.Zcb  -> (always :+ 0xb842L),
      Cext.Zcmp -> always
    )
    for ((cext, encodings) <- cases; half <- encodings) {
      val iss = model(cext, Seq(0x0001L, half, 0xffffL)) // at base + 2; what follows must not show
      iss.step()
      val r = iss.step()
      assert(r.pc == base + 2 && r.inst == half, f"CEXT=$cext $half%04x")
      assert(r.trap.contains(Trap(Trap.Illegal, half)), f"CEXT=$cext $half%04x")
      assert(iss.csr(Csr.Mepc) == base + 2 && iss.csr(Csr.Mtval) == half, f"CEXT=$cext $half%04x")
    }
  }

  "c.ebreak" should "trap as ebreak does" in {
    for (cext <- compressed) {
      val r = model(cext, Seq(0x9002L)).step()
      assert(r.trap.contains(Trap(Trap.Breakpoint, base)) && r.inst == 0x9002L, s"CEXT=$cext")
    }
  }

  "A failed fetch" should "give the address of the halfword that failed" in {
    val fill = Seq.fill(6)(0x0001L) // 12 bytes of c.nop
    for (cext <- compressed) {
      // the RAM ends after 16 bytes. At 14: a 16-bit instruction, then nothing
      val first = ofHalves(cext, 16, fill ++ Seq(0x0001L, 0x4515L))
      for (_ <- 0 until 8) first.step()
      assert(reg(first, "a0") == 5, "the last halfword of the RAM executes")
      val none = first.step()
      assert(none.pc == base + 16 && none.trap.contains(Trap(Trap.InstAccessFault, base + 16)), s"CEXT=$cext")

      // at 14: the first half of addi a0, a0, 100
      val second = ofHalves(cext, 16, fill ++ Seq(0x0001L, 0x0513L))
      for (_ <- 0 until 7) second.step()
      val half = second.step()
      assert(half.pc == base + 14 && half.inst == 0, s"CEXT=$cext")
      assert(half.trap.contains(Trap(Trap.InstAccessFault, base + 16)), "mtval is pc + 2")
      assert(second.csr(Csr.Mepc) == base + 14, "mepc is pc")
    }
  }

  // ---- every instruction of Zca and Zcb

  private val data  = base + 0x400 // s0: 0x8182f3f4 is there and at data + 80
  private val stack = base + 0x500 // sp: and at stack + 168

  /** Sets s0 and sp, s1 = -100, a0 = 0xf0f and a1 = 0xff; a3 and the others are 0 or not used. */
  private val state = asm("""
    auipc s0, 0
    addi  s0, s0, 0x400
    addi  sp, s0, 0x100
    li    a2, 0x8182f3f4
    sw    a2, 0(s0)
    sw    a2, 80(s0)
    sw    a2, 168(sp)
    li    s1, -100
    li    a0, 0xf0f
    li    a1, 0xff
  """)
  private val at = base + 4L * state.size // where the instruction is

  /** What one instruction does to `state`: the record that it must give. */
  private def nothing(half: Long): IssRetire                  = IssRetire(at, half, at + 2)
  private def writes(half: Long, rd: String, value: Long)     = nothing(half).copy(rd = Reg(rd), rdValue = value)
  private def jumps(half: Long, to: Long)                     = nothing(half).copy(nextPc = to)
  private def links(half: Long, to: Long)                     = jumps(half, to).copy(rd = 1, rdValue = at + 2)
  private def stores(half: Long, addr: Long, n: Int, v: Long) =
    nothing(half).copy(mem = Some(MemAccess(addr, write = true, n, v)))
  private def loads(half: Long, rd: String, addr: Long, n: Int, raw: Long, value: Long) =
    writes(half, rd, value).copy(mem = Some(MemAccess(addr, write = false, n, raw)))

  // The offsets have alternating bits, or two bits that the encoding swaps differ, so a wrong order shows.
  private val zca: Seq[(String, IssRetire)] = Seq(
    "c.addi4spn a2, sp, 680"     -> writes(0x1530, "a2", stack + 680),
    "c.lw a2, 80(s0)"            -> loads(0x4830, "a2", data + 80, 4, 0x8182f3f4L, 0x8182f3f4L),
    "c.sw a0, 44(s0)"            -> stores(0xd448, data + 44, 4, 0xf0f),
    "c.nop"                      -> nothing(0x0001),
    "c.addi s1, -20"             -> writes(0x14b1, "s1", 0xffffff88L),
    "c.jal .+1364"               -> links(0x2b91, at + 1364),
    "c.li a2, -7"                -> writes(0x5665, "a2", 0xfffffff9L),
    "c.addi16sp sp, -352"        -> writes(0x710d, "sp", stack - 352),
    "c.lui a2, 0xfffe1"          -> writes(0x7605, "a2", 0xfffe1000L),
    "c.srli s1, 4"               -> writes(0x8091, "s1", 0x0ffffff9L),
    "c.srai s1, 4"               -> writes(0x8491, "s1", 0xfffffff9L),
    "c.andi s1, -16"             -> writes(0x98c1, "s1", 0xffffff90L),
    "c.sub s1, a1"               -> writes(0x8c8d, "s1", 0xfffffe9dL),
    "c.xor a0, a1"               -> writes(0x8d2d, "a0", 0xff0),
    "c.or a0, a1"                -> writes(0x8d4d, "a0", 0xfff),
    "c.and a0, a1"               -> writes(0x8d6d, "a0", 0x00f),
    "c.j .-1366"                 -> jumps(0xb46d, at - 1366),
    "c.beqz a0, .+16, not taken" -> nothing(0xc901),
    "c.beqz a3, .+170, taken"    -> jumps(0xc6cd, at + 170),
    "c.bnez a0, .-172, taken"    -> jumps(0xf931, at - 172),
    "c.bnez a3, .-32, not taken" -> nothing(0xf2e5),
    "c.slli s1, 8"               -> writes(0x04a2, "s1", 0xffff9c00L),
    "c.lwsp t6, 168(sp)"         -> loads(0x5faa, "t6", stack + 168, 4, 0x8182f3f4L, 0x8182f3f4L),
    "c.jr s0"                    -> jumps(0x8402, data),
    "c.mv t6, s1"                -> writes(0x8fa6, "t6", 0xffffff9cL),
    "c.jalr s0"                  -> links(0x9402, data),
    "c.add a0, s1"               -> writes(0x9526, "a0", 0xeab),
    "c.swsp s1, 84(sp)"          -> stores(0xcaa6, stack + 84, 4, 0xffffff9cL),
    // hints: no register changes
    "c.nop 5"        -> nothing(0x0015),
    "c.li zero, 5"   -> nothing(0x4015),
    "c.lui zero, 1"  -> nothing(0x6005),
    "c.mv zero, a0"  -> nothing(0x802a),
    "c.add zero, a0" -> nothing(0x902a),
    "c.addi a0, 0"   -> writes(0x0501, "a0", 0xf0f),
    "c.slli64 a0"    -> writes(0x0502, "a0", 0xf0f),
    "c.srai64 a0"    -> writes(0x8501, "a0", 0xf0f),
    "c.srli64 a0"    -> writes(0x8101, "a0", 0xf0f)
  )

  private val zcb: Seq[(String, IssRetire)] = Seq(
    "c.lbu a2, 3(s0)" -> loads(0x8070, "a2", data + 3, 1, 0x81, 0x81),
    "c.lhu a2, 2(s0)" -> loads(0x8430, "a2", data + 2, 2, 0x8182, 0x8182),
    "c.lh a2, 0(s0)"  -> loads(0x8450, "a2", data, 2, 0xf3f4, 0xfffff3f4L),
    "c.sb a0, 1(s0)"  -> stores(0x8848, data + 1, 1, 0x0f),
    "c.sh s1, 2(s0)"  -> stores(0x8c24, data + 2, 2, 0xff9c),
    "c.zext.b s1"     -> writes(0x9ce1, "s1", 0x9c),
    "c.not a0"        -> writes(0x9d75, "a0", 0xfffff0f0L),
    "c.mul a0, a1"    -> writes(0x9d4d, "a0", 0xefff1)
  )

  private def check(cases: Seq[(String, IssRetire)], cexts: Seq[Cext]): Unit =
    for (cext <- cexts; (name, expected) <- cases) {
      val iss = model(cext, state, Seq(expected.inst))
      while (iss.pc != at) iss.step()
      val before = iss.regs
      val got    = iss.step()
      assert(got == expected, s"CEXT=$cext, $name:\n  ${IssRetire.diff(got, expected).mkString("\n  ")}")
      val after = if (expected.rd == 0) before else before.updated(expected.rd, expected.rdValue)
      assert(iss.regs == after && iss.pc == expected.nextPc, s"CEXT=$cext, $name: the registers")
      expected.mem.filter(_.write).foreach(m => assert(iss.read(m.addr, m.bytes) == m.data, name))
    }

  "Every Zca instruction" should "do what the manual says" in check(zca, compressed)
  "Every Zcb instruction" should "do what the manual says" in check(zcb, Seq(Cext.Zcb, Cext.Zcmp))

  "This spec" should "have a case for every 16-bit instruction that the model decodes" in {
    val others =
      Set("c.ebreak", "cm.push", "cm.pop", "cm.popret", "cm.popretz", "cm.mvsa01", "cm.mva01s") // below or above
    val tested = (zca ++ zcb).map(_._1.takeWhile(_ != ' ')).toSet ++ others
    assert((0L until 0x10000L).flatMap(AsmX.decode16).map(_.name).toSet == tested)
  }

  // ---- micro-operations: rules Z1 to Z13, I1, I4, I7, I8, L2, L4 and L7

  private def zcmp(code: Seq[Long]*): Iss = model(Cext.Zcmp, code: _*)
  private def nops(n: Int)                = Seq.fill(n)(0x0001L)

  /** Sets ra, s0, s1 and s2 to 0x11, 0x20, 0x21 and 0x22, and sp to base + 0x400: 6 instructions. */
  private val setup   = asm("auipc sp, 0; addi sp, sp, 0x400; li ra, 0x11; li s0, 0x20; li s1, 0x21; li s2, 0x22")
  private val sp      = base + 0x400
  private val pushAt  = base + 24 // the instruction after `setup`
  private val setupIs = 6

  private def run(iss: Iss, steps: Int): Seq[IssRetire]     = (0 until steps).map(_ => iss.step())
  private def stored(addr: Long, data: Long)                = Some(MemAccess(addr, write = true, 4, data))
  private def loaded(addr: Long, data: Long)                = Some(MemAccess(addr, write = false, 4, data))
  private def uops(trace: Seq[IssRetire]): Seq[Option[Uop]] = trace.map(_.uop)
  private def numbered(n: Int): Seq[Option[Uop]]            = (1 to n).map(k => Some(Uop(k, n)))

  "cm.push" should "store the registers from the highest down, then ra, and then move sp" in {
    val iss = zcmp(setup, Seq(0xb862L), asm("csrr a1, minstret")) // cm.push {ra, s0-s1}, -16
    run(iss, setupIs)
    val t = run(iss, 4)
    assert(uops(t) == numbered(4) && t.forall(r => r.pc == pushAt && r.inst == 0xb862L))
    assert(t.map(_.mem) == Seq(stored(sp - 4, 0x21), stored(sp - 8, 0x20), stored(sp - 12, 0x11), None))
    assert(t.map(_.nextPc) == Seq(pushAt, pushAt, pushAt, pushAt + 2), "only the last one leaves the pc")
    assert(t.map(_.retired) == Seq(false, false, false, true))
    assert(t.map(_.rd) == Seq(0, 0, 0, 2) && t.last.rdValue == sp - 16 && reg(iss, "sp") == sp - 16)
    iss.step()
    assert(reg(iss, "a1") == setupIs + 1, "minstret counts the whole instruction once")
    assert(t(1).toString.contains("cm.push {ra, s0-s1}, -16 [2/4]") && !t(1).toString.contains("pc <-"), t(1))
  }

  it should "save 13 registers for rlist 15" in {
    val iss = zcmp(setup, Seq(0xb8f2L)) // cm.push {ra, s0-s11}, -64
    run(iss, setupIs)
    val t = run(iss, 14)
    assert(uops(t) == numbered(14))
    assert(t.init.map(_.mem.get.addr) == (1 to 13).map(i => sp - 4 * i))
    assert(t.slice(9, 13).map(_.mem.get.data) == Seq(0x22, 0x21, 0x20, 0x11), "s2, s1, s0, ra")
    assert(reg(iss, "sp") == sp - 64)
  }

  it should "finish even if it overwrites its own code" in {
    // sp is 4 bytes after the push, so its first store replaces the push with s0 = 0, which is illegal
    val iss = zcmp(asm("auipc sp, 0; addi sp, sp, 20; li s0, 0; nop"), Seq(0xb852L), nops(5))
    run(iss, 4)
    val t = run(iss, 3)
    assert(t.head.mem.map(_.addr).contains(base + 16) && t.head.pc == base + 16, "it stores to its own address")
    assert(uops(t) == numbered(3) && t.forall(_.trap.isEmpty) && iss.pc == base + 18)
  }

  "cm.pop" should "load ra first, then the registers from the highest down, and then move sp" in {
    val iss = zcmp(setup, Seq(0xb862L), asm("li ra, 0; li s0, 0; li s1, 0"), Seq(0xba62L)) // cm.pop {ra, s0-s1}, 16
    run(iss, setupIs + 4 + 3)
    val t = run(iss, 4)
    assert(uops(t) == numbered(4))
    assert(t.map(_.mem) == Seq(loaded(sp - 12, 0x11), loaded(sp - 4, 0x21), loaded(sp - 8, 0x20), None))
    assert(t.map(_.rd) == Seq(1, 9, 8, 2))
    assert(Seq("ra", "s0", "s1", "sp").map(reg(iss, _)) == Seq(0x11L, 0x20L, 0x21L, sp))
  }

  "cm.popret and cm.popretz" should "return to the ra that they loaded; cm.popretz clears a0 first" in {
    for ((half, n) <- Seq(0xbe42L -> 3, 0xbc42L -> 4)) { // both {ra}, 16
      val iss = zcmp(setup, asm("li a0, 9; addi ra, sp, -0x300"), Seq(0xb842L, half)) // cm.push {ra}, -16
      run(iss, setupIs + 2 + 2)
      val t = run(iss, n)
      assert(uops(t) == numbered(n), f"$half%04x")
      assert(t.head.mem == loaded(sp - 4, sp - 0x300) && t(1).rd == 2, f"$half%04x")
      assert(t.last.nextPc == sp - 0x300 && iss.pc == sp - 0x300 && t.last.rd == 0, f"$half%04x")
      assert(reg(iss, "a0") == (if (half == 0xbc42L) 0 else 9) && reg(iss, "sp") == sp, f"$half%04x")
    }
  }

  "cm.mvsa01 and cm.mva01s" should "move two registers" in {
    val iss = zcmp(asm("li a0, 5; li a1, 6"), Seq(0xac26L), asm("li s1, 7; li s2, 8"), Seq(0xaceaL))
    run(iss, 2)
    assert(uops(run(iss, 2)) == numbered(2) && reg(iss, "s0") == 5 && reg(iss, "s1") == 6, "cm.mvsa01 s0, s1")
    run(iss, 2)
    assert(uops(run(iss, 2)) == numbered(2) && reg(iss, "a0") == 7 && reg(iss, "a1") == 8, "cm.mva01s s1, s2")
  }

  "An interrupt" should "wait for the last micro-operation once the first one is done" in {
    val enable = asm("li t0, 8; csrw mie, t0; csrw mstatus, t0") // MSIE and MIE
    val at     = pushAt + 12
    for (arrives <- 0 to 4) { // before this many micro-operations are done
      val iss = zcmp(setup, enable, Seq(0xb862L), nops(4))
      run(iss, setupIs + 3 + arrives)
      iss.mipHw = 1L << Trap.Msi
      if (arrives > 0) {
        val rest = run(iss, 4 - arrives)
        assert(uops(rest) == numbered(4).drop(arrives), s"after $arrives")
      }
      val r = iss.step()
      assert(r.trap.map(_.cause).contains(Trap.interruptCause(Trap.Msi)) && r.uop.isEmpty, s"after $arrives")
      assert(iss.csr(Csr.Mepc) == (if (arrives == 0) at else at + 2), s"after $arrives")
      assert(reg(iss, "sp") == (if (arrives == 0) sp else sp - 16), s"after $arrives")
    }
  }

  "A micro-operation that traps" should "leave sp and the pc, and let the whole instruction run again" in {
    // 0: sp is 4 bytes into the RAM, so the second store of the push is below it. 20: the handler
    val iss = zcmp(
      asm("auipc t0, 0; addi sp, t0, 4; addi t1, t0, 20; csrw mtvec, t1"),
      Seq(0xb852L) ++ nops(1), // 16: cm.push {ra, s0}, -16
      asm("addi sp, t0, 0x400; mret")
    )
    run(iss, 4)
    val first = iss.step()
    assert(first.uop.contains(Uop(1, 3)) && first.mem.map(_.addr).contains(base))
    val r = iss.step()
    assert(r.trap.contains(Trap(Trap.StoreAccess, base - 4)) && r.uop.isEmpty && !r.retired, r)
    assert(r.pc == base + 16 && r.inst == 0xb852L && r.mem.isEmpty && iss.csr(Csr.Mepc) == base + 16)
    assert(reg(iss, "sp") == base + 4, "sp has not moved")
    run(iss, 2)
    val again = run(iss, 3)
    assert(uops(again) == numbered(3) && again.head.mem.map(_.addr).contains(sp - 4), "from the first micro-operation")
    assert(iss.csr(Csr.Minstret) == 4 + 2 + 1)
  }
}
