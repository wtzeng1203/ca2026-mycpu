// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.pipeline

import chisel3._
import chisel3.util._
import chisel3.simulator.scalatest.ChiselSim
import mycpu.common.MemMap
import org.scalatest.flatspec.AnyFlatSpec

import scala.collection.mutable
import scala.util.Random
import scala.util.hashing.byteswap32

/** The fetch unit and the [[Aligner]] behind it, connected as in the core. */
class FetchBox(depth: Int) extends Module {
  val io = IO(new Bundle {
    val imem        = new riscv.MemPort
    val redirect    = Input(Valid(UInt(32.W)))  // the whole target, also one that is 2 modulo 4
    val deq         = Decoupled(new AlignedInst)
    val expected_pc = Output(UInt(32.W))
    val word        = Output(Valid(UInt(32.W))) // the pc of the word at the head of the queue
  })
  val fetch   = Module(new Fetch(MemMap.ramBase, depth, ialign16 = true))
  val aligner = Module(new Aligner(MemMap.ramBase))
  fetch.io.imem <> io.imem
  fetch.io.active         := !reset.asBool
  fetch.io.redirect.valid := io.redirect.valid
  fetch.io.redirect.bits  := Cat(io.redirect.bits(31, 2), 0.U(2.W))
  aligner.io.enq <> fetch.io.deq
  aligner.io.redirect := io.redirect
  io.deq <> aligner.io.deq
  io.expected_pc := aligner.io.expected_pc
  io.word.valid  := fetch.io.deq.valid
  io.word.bits   := fetch.io.deq.bits.pc
}

/** The aligner (rules B1 to B6 of docs/rvc/rules.md) behind the fetch unit, for every `fetchDepth`
  * of the specification. In every cycle the outputs are compared with what the memory holds:
  *   - the instructions are those of the memory, in order, from the target of the last redirect;
  *   - an instruction is there as soon as its last word is at the head of the queue, so a stream
  *     has one instruction per cycle (the first fixed gate of the specification);
  *   - the requests go up by one word from the target, so no word is asked for twice between two
  *     redirects (the second fixed gate);
  *   - a failed fetch is reported at the half that failed.
  */
class FetchSpec extends AnyFlatSpec with ChiselSim {
  private val depths = Seq(1, 2, 4, 16)

  /** The contents of one part of the memory: how many first halves in 100 start a 32-bit
    * instruction, and how many words in 100 cannot be read.
    */
  private case class Region(longs: Int, faults: Int)
  private val mixed      = 0
  private val regions    = Seq(Region(50, 0), Region(95, 0), Region(5, 0), Region(50, 5))
  private val regionSize = 0x10000L

  private def region(addr: Long): Region = regions(((addr - MemMap.ramBase) / regionSize).toInt)
  private def draw(addr: Long): Int      = byteswap32(byteswap32((addr >>> 1).toInt) + 1)

  private def half(addr: Long): Long = {
    val r    = draw(addr)
    val long = (r >>> 16) % 100 < region(addr).longs
    (if (long) r | 3 else (r & ~3) | ((r >>> 8) & 0xff) % 3) & 0xffffL
  }
  private def fails(word: Long): Boolean = (draw(word + 0x40000000L) >>> 8) % 100 < region(word).faults
  private def wordOf(addr: Long): Long   = addr & ~3L

  /** The instruction at a pc. `last` is the word with its last half, or the word that failed. */
  private case class Want(inst: Long, compressed: Boolean, fault: Boolean, upper: Boolean, last: Long) {
    override def toString: String = f"[inst $inst%08x, compressed $compressed, fault $fault, fault_upper $upper]"
  }

  private def want(pc: Long): Want = {
    val first  = wordOf(pc)
    val second = wordOf(pc + 2)
    if (fails(first)) Want(0, compressed = false, fault = true, upper = false, first)
    else if ((half(pc) & 3) != 3) Want(half(pc), compressed = true, fault = false, upper = false, first)
    else if (fails(second)) Want(0, compressed = false, fault = true, upper = true, second)
    else Want(half(pc) | half(pc + 2) << 16, compressed = false, fault = false, upper = false, second)
  }

  /** How one part of a run behaves: the most cycles a response takes, and how often in 100 cycles ID
    * takes an instruction, the memory accepts a request, and a redirect comes.
    */
  private case class Phase(region: Int, latency: Int, ready: Int, accept: Int, redirect: Int, cycles: Int)

  /** Runs the phases, each from a redirect into its region, and checks every cycle. The result is the
    * number of instructions handed over in each phase.
    */
  private def run(c: FetchBox, seed: Int, phases: Seq[Phase]): Seq[Int] = {
    val rnd                = new Random(seed)
    def chance(in100: Int) = rnd.nextInt(100) < in100
    val pending            = mutable.Queue.empty[(Long, Int)] // address, the first cycle of its response
    var cycle              = 0
    var pc                 = MemMap.ramBase                   // the next instruction
    var taken              = pc - 4                           // the last word that the aligner has taken from the queue
    var request            = pc                               // the next request
    var stopped             = false // a fault was handed over: the core redirects, nothing counts
    var idle                = 0     // cycles without an instruction
    def hex(x: Long)        = f"0x$x%08x"
    def peek(x: UInt): Long = x.peek().litValue.toLong

    c.reset.poke(true.B)
    c.io.redirect.valid.poke(false.B)
    c.io.deq.ready.poke(false.B)
    c.io.imem.req.ready.poke(false.B)
    c.io.imem.resp.valid.poke(false.B)
    c.clock.step()
    c.reset.poke(false.B)

    for (phase <- phases) yield {
      var handed = 0
      for (n <- 0 until phase.cycles) {
        val redirect = n == 0 || chance(phase.redirect) || (stopped && chance(30))
        // the first target of a phase is 0 modulo 4, a later one is any even address
        val offset = if (n == 0) rnd.nextInt(0x1000) * 4L else rnd.nextInt(0x4000) * 2L
        val target = MemMap.ramBase + phase.region * regionSize + offset
        val ready  = chance(phase.ready)
        c.io.redirect.valid.poke(redirect.B)
        c.io.redirect.bits.poke(target.U)
        c.io.deq.ready.poke(ready.B)

        // the memory: responses in order, the earliest in the cycle of the request
        val accept = chance(phase.accept)
        c.io.imem.req.ready.poke(accept.B)
        if (accept && c.io.imem.req.valid.peek().litToBoolean) {
          val addr = peek(c.io.imem.req.bits.addr)
          assert(addr == request, s"cycle $cycle: request for ${hex(addr)}, expected ${hex(request)}")
          request += 4
          pending.enqueue((addr, cycle + rnd.nextInt(phase.latency + 1)))
        }
        val answer = pending.headOption.exists(_._2 <= cycle)
        c.io.imem.resp.valid.poke(answer.B)
        if (answer) {
          val (addr, _) = pending.dequeue()
          c.io.imem.resp.bits.error.poke(fails(addr).B)
          c.io.imem.resp.bits.rdata.poke((half(addr) | half(addr + 2) << 16).U)
        }

        if (!stopped) {
          val w     = want(pc)
          val at    = s"cycle $cycle (region ${phase.region}), pc ${hex(pc)}"
          val valid = c.io.deq.valid.peek().litToBoolean
          val head  = c.io.word.valid.peek().litToBoolean
          assert(peek(c.io.expected_pc) == pc, s"$at: expected_pc is ${hex(peek(c.io.expected_pc))}")
          if (head) {
            val word = peek(c.io.word.bits)
            assert(
              word == taken + 4,
              s"$at: the head of the queue is ${hex(word)}, and the aligner should have taken ${hex(taken)} last"
            )
          }
          val complete = w.last <= taken || (w.last == taken + 4 && head)
          assert(
            valid == complete,
            s"$at: deq.valid is $valid, but the instruction is ${if (complete) "" else "not "}there"
          )
          if (valid) {
            val got = Want(
              peek(c.io.deq.bits.inst),
              c.io.deq.bits.compressed.peek().litToBoolean,
              c.io.deq.bits.fault.peek().litToBoolean,
              c.io.deq.bits.fault_upper.peek().litToBoolean,
              w.last
            )
            // the length of a failed fetch means nothing
            val same = got.copy(compressed = got.compressed && !w.fault) == w
            assert(
              same && peek(c.io.deq.bits.pc) == pc,
              s"$at: got pc ${hex(peek(c.io.deq.bits.pc))} $got, expected $w"
            )
          }
          idle = if (valid && ready) 0 else idle + 1
          assert(idle < 200, s"$at: no instruction for $idle cycles")
          if (valid && ready) {
            handed += 1
            taken = taken.max(w.last)
            pc += (if (w.compressed) 2 else 4)
            stopped = w.fault
          } else if (!valid && head) taken += 4 // the first half of an instruction that crosses a word
        }
        if (redirect) {
          pc = target
          taken = wordOf(target) - 4
          request = wordOf(target)
          stopped = false
          idle = 0
        }
        c.clock.step()
        cycle += 1
      }
      handed
    }
  }

  for (depth <- depths)
    s"The aligner with fetchDepth $depth" should "hand over every instruction once, for any delay and any redirect" in {
      simulate(new FetchBox(depth)) { c =>
        val phases =
          for (region <- regions.indices; latency <- Seq(0, 1, 4); ready <- Seq(100, 50); accept <- Seq(100, 60))
            yield Phase(region, latency, ready, accept, redirect = 4, cycles = 250)
        run(c, seed = depth, phases)
      }
    }

  // with one place the fetch unit itself has a word only in every other cycle
  for (depth <- depths if depth >= 2)
    it should s"hand over one instruction per cycle from a memory without delay, fetchDepth $depth" in {
      simulate(new FetchBox(depth)) { c =>
        val cycles = 1000
        val handed = run(c, seed = 1, Seq(Phase(mixed, latency = 0, ready = 100, accept = 100, redirect = 0, cycles)))
        // the redirect, the request, and the word in the queue
        assert(handed.head >= cycles - 2, s"${handed.head} instructions in $cycles cycles")
      }
    }
}
