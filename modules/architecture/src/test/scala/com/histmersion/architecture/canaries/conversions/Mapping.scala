package com.histmersion
package architecture.canaries.conversions

import io.scalaland.chimney.syntax.*

object Mapping:
  final case class Domain(count: Int)
  final case class Wire(count: Int)
  final case class Stored(count: Int)

  def handwritten(input: Domain): Wire = new Wire(input.count)
  def persisted(input: Domain): Stored = new Stored(input.count)
  def generated(input: Domain): Wire = input.transformInto[Wire]
  def restored(input: Stored): Domain = input.transformInto[Domain]
