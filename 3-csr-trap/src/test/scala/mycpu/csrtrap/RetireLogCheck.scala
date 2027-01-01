// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package mycpu.csrtrap

import mycpu.common.Cext

/** `mycpu.common.RetireLogCheck` for the T3 system: compares `+retire-log`s of a T3 Verilator
  * model with [[T3.model]] (`make cosim-programs`). The model takes every interrupt itself, from
  * the `mip` of each record. `--tick=<n>` gives the CLINT's tick divisor of the model, and
  * `--cext=<none|c|zcb|zcmp>` its compressed extensions (T4).
  */
object RetireLogCheck {

  /** Arguments: `[--tick=<n>] [--cext=<name>] [--stalls] (<elf> <retire log>)...`. Exits nonzero on
    * a difference.
    */
  def main(args: Array[String]): Unit = {
    val names                = Seq("tick", "cext")
    def option(name: String) = args.filter(_.startsWith(s"--$name=")).lastOption.map(_.stripPrefix(s"--$name="))
    val divisor              = option("tick").map(_.toInt).getOrElse(1)
    val cext                 = option("cext").map(Cext(_)).getOrElse(Cext.Off)
    val rest                 = args.filterNot(a => names.exists(n => a.startsWith(s"--$n=")))
    mycpu.common.RetireLogCheck.run(rest, T3.model(divisor, cext))
  }
}
