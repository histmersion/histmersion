package com.histmersion
package fixture

import com.histmersion.{Ascii, WireEnumValues}
import io.github.iltotore.iron.constraint.any.Pure

enum Severity:
  case Blocking, Info

object Severity:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  given WireEnumValues[Severity]:
    def all: Array[Severity] = values
    def wire(e: Severity): WireEnumValues.Wire = WireEnumValues.Wire((Ascii.lower((e.toString))))
    def fromWire(s: WireEnumValues.Wire): Option[Severity] = values.find(_.toString.equalsIgnoreCase((s).value.trim))

enum JobState:
  case Running, Done

object JobState:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  given WireEnumValues[JobState]:
    def all: Array[JobState] = values
    def wire(e: JobState): WireEnumValues.Wire =
      WireEnumValues.Wire((Wire(e.toString.toLowerCase(java.util.Locale.ROOT))).value)
    def fromWire(s: WireEnumValues.Wire): Option[JobState] =
      values.find(_.toString.equalsIgnoreCase((s).value))
