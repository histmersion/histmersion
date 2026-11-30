package com.histmersion
package api.automation

import com.histmersion.api.WireEnumValues
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.Wording

enum ScheduleKind(val wire: ScheduleKind.Wire, val pipeline: Pipeline) derives CanEqual:
  case Currency extends ScheduleKind(ScheduleKind.Wire("currency"), Pipeline.CurrencyCheck)
  case Acquisition extends ScheduleKind(ScheduleKind.Wire("acquisition"), Pipeline.AcquisitionSweep)

object ScheduleKind:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure], EnumWire[ScheduleKind]:
    given Display[T] = Display(wire => Wording.humanize(Wording.Id(wire.value)))
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))

  def parse(s: Wire): Option[ScheduleKind] = values.find(_.wire == s.normalised)
  given WireEnumValues[ScheduleKind]:
    def all: Array[ScheduleKind] = values
    def wire(e: ScheduleKind): WireEnumValues.Wire = WireEnumValues.Wire.of(e.wire)
    def fromWire(s: WireEnumValues.Wire): Option[ScheduleKind] = parse(Wire.of(s))
