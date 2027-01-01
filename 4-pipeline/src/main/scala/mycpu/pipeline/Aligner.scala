// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.pipeline

import chisel3._
import chisel3.util._

/** A complete instruction with its PC, length and fetch fault status.
  * `inst` holds the raw instruction bits, or zero on a fetch fault.
  */
class AlignedInst extends FetchedInst {
  val compressed  = Bool()
  val fault_upper = Bool() // Only the second half failed, so mtval is pc + 2
}

/** Aligns fetched words into 16-bit or 32-bit instructions.
  *
  * An unused upper halfword is saved for the next instruction.
  * A 32-bit instruction may span two fetched words.
  * A redirect discards the saved halfword and sets the new PC.
  */
class Aligner(resetPc: Long) extends Module {
  val io = IO(new Bundle {
    val enq         = Flipped(Decoupled(new FetchedInst))
    val redirect    = Input(Valid(UInt(32.W)))
    val deq         = Decoupled(new AlignedInst)
    val expected_pc = Output(UInt(32.W))
  })

  // Aligner state
  val pc         = RegInit(resetPc.U(32.W))
  val left_valid = RegInit(false.B)
  val left_half  = Reg(UInt(16.W))
  val left_fault = Reg(Bool())

  io.expected_pc := pc

  // Split the fetched word into two halfwords
  val lower_half = io.enq.bits.inst(15, 0)
  val upper_half = io.enq.bits.inst(31, 16)

  // Select the first halfword and its fault status
  val first_half = Mux(
    left_valid,
    left_half,
    Mux(pc(1), upper_half, lower_half)
  )

  val first_fault = Mux(
    left_valid,
    left_fault,
    io.enq.bits.fault
  )

  // Determine the instruction length and word boundary
  val is_long    = !first_fault && (first_half(1, 0) === "b11".U)
  val cross_word = left_valid && is_long
  val first_only = !left_valid && pc(1) && is_long

  // A saved 16-bit instruction does not need another fetched word
  val need_word = !left_valid || cross_word

  // Fetch and ID handshake
  io.deq.valid := !first_only &&
    (!need_word || io.enq.valid)

  io.enq.ready := first_only ||
    (need_word && io.deq.ready)

  // Fetch fault handling
  val fault_upper = cross_word && io.enq.bits.fault
  val fault       = first_fault || fault_upper

  // A failed fetch at a word boundary advances by four bytes
  val compressed = Mux(
    first_fault,
    left_valid || pc(1),
    !is_long
  )

  // Assemble the raw instruction
  val raw_inst = Mux(
    cross_word,
    Cat(lower_half, left_half),
    Mux(
      is_long,
      io.enq.bits.inst,
      Cat(0.U(16.W), first_half)
    )
  )

  // Output to ID
  io.deq.bits.pc          := pc
  io.deq.bits.inst        := Mux(fault, 0.U(32.W), raw_inst)
  io.deq.bits.compressed  := compressed
  io.deq.bits.fault       := fault
  io.deq.bits.fault_upper := fault_upper

  // Save the first half of a 32-bit instruction at PC[1] = 1
  when(first_only && io.enq.fire) {
    left_valid := true.B
    left_half  := upper_half
    left_fault := io.enq.bits.fault
  }

  // Advance only when ID accepts a complete instruction
  when(io.deq.fire) {
    pc := pc + Mux(compressed, 2.U(32.W), 4.U(32.W))

    // Keep the unused upper halfword
    when(cross_word || (!left_valid && !pc(1) && compressed)) {
      left_valid := true.B
      left_half  := upper_half
      left_fault := io.enq.bits.fault
    }.otherwise {
      left_valid := false.B
    }
  }

  // A redirect overrides all other state updates
  when(io.redirect.valid) {
    pc         := io.redirect.bits
    left_valid := false.B
  }

  // Check the address of the next fetched word
  val queue_pc = Mux(
    left_valid,
    pc + 2.U(32.W),
    pc
  )

  when(io.enq.valid) {
    assert(
      io.enq.bits.pc === Cat(queue_pc(31, 2), 0.U(2.W)),
      "Unexpected fetch queue PC"
    )
  }
}
