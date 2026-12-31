// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.

package ooo

import chisel3._
import chisel3.util._

/** Sizes of the core. The defaults are those of the prototype (docs/parameters.md). */
case class CoreParams(
    decodeWidth: Int = 4, // instructions fetched, decoded and dispatched per cycle
    robEntries: Int = 32, // instructions between dispatch and retirement
    issueWidth: Int = 4,  // integer units
    retireWidth: Int = 8, // instructions retired per cycle
    lineBytes: Int = 64,  // size of a memory transfer
    resetPc: BigInt = BigInt("80000000", 16)
) {
  require(isPow2(decodeWidth) && isPow2(robEntries) && isPow2(lineBytes), "these sizes must be powers of two")
  require(robEntries >= 32, "a source names a ROB entry or a register with the same index field")
  require(issueWidth >= 1 && retireWidth >= 1 && retireWidth <= robEntries && decodeWidth <= robEntries)
  require(blockBytes <= lineBytes, "a fetch block must fit in a line")

  def blockBytes: Int   = 4 * decodeWidth
  def robIndexBits: Int = log2Ceil(robEntries)
  def lineBits: Int     = 8 * lineBytes
}
