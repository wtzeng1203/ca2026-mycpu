// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.pipeline

import chisel3._
import chisel3.util._
import mycpu.common.Cext

/** Classifies each 16-bit instruction encoding. */
object RvcClass extends ChiselEnum {
  val Long, Legal, Sequence, Hint, Reserved, Custom, Illegal = Value
}

/** Decodes a 16-bit instruction and expands supported compressed
  * instructions into 32-bit instructions.
  *
  * `cls` depends only on the encoding, regardless of CEXT.
  * `execute` indicates whether the core can execute the instruction
  * with its configured CEXT.
  * `inst` stays zero when the decoder rejects an encoding.
  */
class Rvc(cext: Cext) extends Module {
  val io = IO(new Bundle {
    val half    = Input(UInt(16.W))
    val cls     = Output(RvcClass())
    val execute = Output(Bool())
    val inst    = Output(UInt(32.W))
  })

  val half = io.half

  // Default outputs
  io.cls     := RvcClass.Reserved
  io.execute := false.B
  io.inst    := 0.U(32.W)

  // RV32I opcodes
  val opImm  = "b0010011".U(7.W)
  val load   = "b0000011".U(7.W)
  val store  = "b0100011".U(7.W)
  val opReg  = "b0110011".U(7.W)
  val branch = "b1100011".U(7.W)
  val jal    = "b1101111".U(7.W)
  val jalr   = "b1100111".U(7.W)
  val lui    = "b0110111".U(7.W)

  // Instruction formats
  def iType(imm: UInt, rs1: UInt, funct3: UInt, rd: UInt, opcode: UInt): UInt = {
    Cat(imm, rs1, funct3, rd, opcode)
  }

  def sType(imm: UInt, rs2: UInt, rs1: UInt, funct3: UInt, opcode: UInt): UInt = {
    Cat(imm(11, 5), rs2, rs1, funct3, imm(4, 0), opcode)
  }

  def rType(funct7: UInt, rs2: UInt, rs1: UInt, funct3: UInt, rd: UInt, opcode: UInt): UInt = {
    Cat(funct7, rs2, rs1, funct3, rd, opcode)
  }

  def bType(imm: UInt, rs2: UInt, rs1: UInt, funct3: UInt, opcode: UInt): UInt = {
    Cat(
      imm(12),
      imm(10, 5),
      rs2,
      rs1,
      funct3,
      imm(4, 1),
      imm(11),
      opcode
    )
  }

  def jType(imm: UInt, rd: UInt, opcode: UInt): UInt = {
    Cat(
      imm(20),
      imm(10, 1),
      imm(11),
      imm(19, 12),
      rd,
      opcode
    )
  }

  def uType(imm: UInt, rd: UInt, opcode: UInt): UInt = {
    Cat(imm, rd, opcode)
  }

  // Shared fields
  val rd    = half(11, 7)
  val rs2   = half(6, 2)
  val imm6  = Cat(half(12), half(6, 2))
  val imm12 = Cat(Fill(6, half(12)), imm6)

  // Compressed register fields: x8-x15
  val rdPrime  = Cat("b01".U(2.W), half(4, 2)) // Bits 4:2, quadrant 0 only
  val rs1Prime = Cat("b01".U(2.W), half(9, 7))
  val rs2Prime = Cat("b01".U(2.W), half(4, 2))

  // C.LW and C.SW
  val lwSwImm = Cat(
    0.U(5.W),
    half(5),
    half(12, 10),
    half(6),
    0.U(2.W)
  )

  // C.JAL and C.J
  val jumpImm = Cat(
    Fill(9, half(12)),
    half(12),
    half(8),
    half(10, 9),
    half(6),
    half(7),
    half(2),
    half(11),
    half(5, 3),
    0.U(1.W)
  )

  // C.BEQZ and C.BNEZ
  val branchImm = Cat(
    Fill(4, half(12)),
    half(12),
    half(6, 5),
    half(2),
    half(11, 10),
    half(4, 3),
    0.U(1.W)
  )

  // C.ADDI16SP
  val addi16spImm = Cat(
    Fill(2, half(12)),
    half(12),
    half(4, 3),
    half(5),
    half(2),
    half(6),
    0.U(4.W)
  )

  // C.LUI
  val luiImm = Cat(Fill(14, half(12)), imm6)

  // C.LWSP
  val lwspImm = Cat(
    0.U(4.W),
    half(3, 2),
    half(12),
    half(6, 4),
    0.U(2.W)
  )

  // C.SWSP
  val swspImm = Cat(
    0.U(4.W),
    half(8, 7),
    half(12, 9),
    0.U(2.W)
  )

  switch(half(1, 0)) {

    // Quadrant 0
    is("b00".U) {
      switch(half(15, 13)) {

        // C.ADDI4SPN
        is("b000".U) {
          val imm = Cat(
            0.U(2.W),
            half(10, 7),
            half(12, 11),
            half(5),
            half(6),
            0.U(2.W)
          )

          when(half === 0.U(16.W)) {
            io.cls := RvcClass.Illegal
          }.elsewhen(imm =/= 0.U) {
            io.cls     := RvcClass.Legal
            io.execute := true.B
            io.inst    := iType(
              imm,
              2.U(5.W),
              "b000".U(3.W),
              rdPrime,
              opImm
            )
          }
        }

        // C.LW
        is("b010".U) {
          io.cls     := RvcClass.Legal
          io.execute := true.B
          io.inst    := iType(
            lwSwImm,
            rs1Prime,
            "b010".U(3.W),
            rdPrime,
            load
          )
        }

        // C.SW
        is("b110".U) {
          io.cls     := RvcClass.Legal
          io.execute := true.B
          io.inst    := sType(
            lwSwImm,
            rs2Prime,
            rs1Prime,
            "b010".U(3.W),
            store
          )
        }

        // Zcb: classification only
        is("b100".U) {
          val sub = half(12, 10)

          when(
            (sub === "b000".U) ||
              (sub === "b001".U) ||
              (sub === "b010".U) ||
              ((sub === "b011".U) && !half(6))
          ) {
            io.cls := RvcClass.Legal
          }
        }
      }
    }

    // Quadrant 1
    is("b01".U) {
      switch(half(15, 13)) {

        // C.NOP and C.ADDI
        is("b000".U) {
          val rdZero  = rd === 0.U
          val immZero = imm6 === 0.U

          io.cls := Mux(
            rdZero === immZero,
            RvcClass.Legal,
            RvcClass.Hint
          )

          io.execute := true.B
          io.inst    := iType(
            imm12,
            rd,
            "b000".U(3.W),
            rd,
            opImm
          )
        }

        // C.JAL
        is("b001".U) {
          io.cls     := RvcClass.Legal
          io.execute := true.B
          io.inst    := jType(
            jumpImm,
            1.U(5.W),
            jal
          )
        }

        // C.LI
        is("b010".U) {
          io.cls := Mux(
            rd === 0.U,
            RvcClass.Hint,
            RvcClass.Legal
          )

          io.execute := true.B
          io.inst    := iType(
            imm12,
            0.U(5.W),
            "b000".U(3.W),
            rd,
            opImm
          )
        }

        // C.ADDI16SP and C.LUI
        is("b011".U) {
          when(imm6 =/= 0.U) {
            io.execute := true.B

            when(rd === 2.U) {
              io.cls  := RvcClass.Legal
              io.inst := iType(
                addi16spImm,
                2.U(5.W),
                "b000".U(3.W),
                2.U(5.W),
                opImm
              )
            }.otherwise {
              io.cls := Mux(
                rd === 0.U,
                RvcClass.Hint,
                RvcClass.Legal
              )

              io.inst := uType(
                luiImm,
                rd,
                lui
              )
            }
          }
        }

        // Arithmetic instructions
        is("b100".U) {
          switch(half(11, 10)) {

            // C.SRLI and C.SRAI
            is("b00".U, "b01".U) {
              val shamt = half(6, 2)

              when(half(12)) {
                io.cls := RvcClass.Custom
              }.otherwise {
                val funct7 = Mux(
                  half(10),
                  "b0100000".U(7.W),
                  "b0000000".U(7.W)
                )

                io.cls := Mux(
                  shamt === 0.U,
                  RvcClass.Hint,
                  RvcClass.Legal
                )

                io.execute := true.B
                io.inst    := iType(
                  Cat(funct7, shamt),
                  rs1Prime,
                  "b101".U(3.W),
                  rs1Prime,
                  opImm
                )
              }
            }

            // C.ANDI
            is("b10".U) {
              io.cls     := RvcClass.Legal
              io.execute := true.B
              io.inst    := iType(
                imm12,
                rs1Prime,
                "b111".U(3.W),
                rs1Prime,
                opImm
              )
            }

            // Register arithmetic and Zcb
            is("b11".U) {
              val op = half(6, 5)

              when(!half(12)) {
                val funct7 = Mux(
                  op === "b00".U,
                  "b0100000".U(7.W),
                  "b0000000".U(7.W)
                )

                val funct3 = MuxLookup(
                  op,
                  "b000".U(3.W)
                )(
                  Seq(
                    "b00".U -> "b000".U(3.W), // SUB
                    "b01".U -> "b100".U(3.W), // XOR
                    "b10".U -> "b110".U(3.W), // OR
                    "b11".U -> "b111".U(3.W)  // AND
                  )
                )

                io.cls     := RvcClass.Legal
                io.execute := true.B
                io.inst    := rType(
                  funct7,
                  rs2Prime,
                  rs1Prime,
                  funct3,
                  rs1Prime,
                  opReg
                )
              }.otherwise {
                val sub = half(4, 2)

                // C.MUL and other Zcb instructions
                when(
                  (op === "b10".U) ||
                    ((op === "b11".U) &&
                      ((sub <= "b011".U) ||
                        (sub === "b101".U)))
                ) {
                  io.cls := RvcClass.Legal
                }
              }
            }
          }
        }

        // C.J
        is("b101".U) {
          io.cls     := RvcClass.Legal
          io.execute := true.B
          io.inst    := jType(
            jumpImm,
            0.U(5.W),
            jal
          )
        }

        // C.BEQZ and C.BNEZ
        is("b110".U, "b111".U) {
          val funct3 = Mux(
            half(13),
            "b001".U(3.W),
            "b000".U(3.W)
          )

          io.cls     := RvcClass.Legal
          io.execute := true.B
          io.inst    := bType(
            branchImm,
            0.U(5.W),
            rs1Prime,
            funct3,
            branch
          )
        }
      }
    }

    // Quadrant 2
    is("b10".U) {
      switch(half(15, 13)) {

        // C.SLLI
        is("b000".U) {
          val shamt = half(6, 2)

          when(half(12)) {
            io.cls := RvcClass.Custom
          }.otherwise {
            io.cls := Mux(
              (rd === 0.U) || (shamt === 0.U),
              RvcClass.Hint,
              RvcClass.Legal
            )

            io.execute := true.B
            io.inst    := iType(
              Cat(0.U(7.W), shamt),
              rd,
              "b001".U(3.W),
              rd,
              opImm
            )
          }
        }

        // C.LWSP
        is("b010".U) {
          when(rd =/= 0.U) {
            io.cls     := RvcClass.Legal
            io.execute := true.B
            io.inst    := iType(
              lwspImm,
              2.U(5.W),
              "b010".U(3.W),
              rd,
              load
            )
          }
        }

        // C.JR, C.MV, C.EBREAK, C.JALR and C.ADD
        is("b100".U) {
          when(rs2 === 0.U) {
            when(rd === 0.U) {

              // C.EBREAK
              when(half(12)) {
                io.cls     := RvcClass.Legal
                io.execute := true.B
                io.inst    := "h00100073".U(32.W)
              }
            }.otherwise {

              // C.JR and C.JALR
              val link = Mux(
                half(12),
                1.U(5.W),
                0.U(5.W)
              )

              io.cls     := RvcClass.Legal
              io.execute := true.B
              io.inst    := iType(
                0.U(12.W),
                rd,
                "b000".U(3.W),
                link,
                jalr
              )
            }
          }.otherwise {

            // C.MV and C.ADD
            val src1 = Mux(
              half(12),
              rd,
              0.U(5.W)
            )

            io.cls := Mux(
              rd === 0.U,
              RvcClass.Hint,
              RvcClass.Legal
            )

            io.execute := true.B
            io.inst    := rType(
              0.U(7.W),
              rs2,
              src1,
              "b000".U(3.W),
              rd,
              opReg
            )
          }
        }

        // Zcmp: classification only
        is("b101".U) {
          val sub   = half(12, 8)
          val rlist = half(7, 4)

          // CM.PUSH, CM.POP, CM.POPRETZ and CM.POPRET
          val stackOp = (
            (sub === "b11000".U) ||
              (sub === "b11010".U) ||
              (sub === "b11100".U) ||
              (sub === "b11110".U)
          ) && (rlist >= 4.U)

          // CM.MVSA01
          val mvsa01 =
            (half(12, 10) === "b011".U) &&
              (half(6, 5) === "b01".U) &&
              (half(9, 7) =/= half(4, 2))

          // CM.MVA01S
          val mva01s =
            (half(12, 10) === "b011".U) &&
              (half(6, 5) === "b11".U)

          when(stackOp || mvsa01 || mva01s) {
            io.cls := RvcClass.Sequence
          }
        }

        // C.SWSP
        is("b110".U) {
          io.cls     := RvcClass.Legal
          io.execute := true.B
          io.inst    := sType(
            swspImm,
            rs2,
            2.U(5.W),
            "b010".U(3.W),
            store
          )
        }
      }
    }

    // Quadrant 3: 32-bit instruction
    is("b11".U) {
      io.cls     := RvcClass.Long
      io.execute := true.B
    }
  }
}
