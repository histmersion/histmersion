package com.histmersion
package domain.automation

import io.github.iltotore.iron.constraint.any.Pure
enum ItemStatus(val wire: ItemStatus.Wire) derives CanEqual:
  case Pending extends ItemStatus(ItemStatus.Wire("pending"))
  case Held extends ItemStatus(ItemStatus.Wire("held"))
  case Active extends ItemStatus(ItemStatus.Wire("active"))
  case Done extends ItemStatus(ItemStatus.Wire("done"))
  case Stopped extends ItemStatus(ItemStatus.Wire("stopped"))
  case Failed extends ItemStatus(ItemStatus.Wire("failed"))
  case Cancelled extends ItemStatus(ItemStatus.Wire("cancelled"))

  def isFinal: Boolean = (this == Done || this == Stopped || this == Failed || this == Cancelled)

object ItemStatus:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))

  def parse(s: Wire): Option[ItemStatus] = values.find(_.wire == s.normalised)
