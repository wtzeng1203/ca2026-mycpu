// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.common

/** The compressed extensions a core has (the option `CEXT`). Each value includes the ones before it. */
sealed abstract class Cext(val name: String, level: Int) {

  /** Zca: 16-bit instructions, so an instruction may start at any even address (IALIGN = 16). */
  def c: Boolean = level >= 1

  /** Zcb, without the three instructions that need Zbb. */
  def zcb: Boolean = level >= 2

  /** Zcmp: push, pop and double move. */
  def zcmp: Boolean = level >= 3

  override def toString: String = name
}

object Cext {

  /** No compressed instruction. */
  case object Off extends Cext("none", 0)

  /** Zca only. */
  case object C extends Cext("c", 1)

  /** Zca and Zcb. */
  case object Zcb extends Cext("zcb", 2)

  /** Zca, Zcb and Zcmp. */
  case object Zcmp extends Cext("zcmp", 3)

  val all: Seq[Cext] = Seq(Off, C, Zcb, Zcmp)

  /** The value called `name`. */
  def apply(name: String): Cext =
    all
      .find(_.name == name)
      .getOrElse(throw new IllegalArgumentException(s"unknown cext '$name' (${all.mkString(", ")})"))
}
