package com.histmersion
package fixture

import com.histmersion.{Ascii, WireEnumValues}
import io.github.iltotore.iron.constraint.any.Pure

enum Level:
  case High, Low

  def wire: Level.Wire = Level.Wire(Ascii.lower((toString)))

object Level:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  def fromString(s: Wire): Option[Level] =
    values.find(_.toString.equalsIgnoreCase((s).value))

  given WireEnumValues[Level]:
    def all: Array[Level] = values
    def wire(e: Level): WireEnumValues.Wire = WireEnumValues.Wire((Wire(e.toString.toLowerCase)).value)
    def fromWire(s: WireEnumValues.Wire): Option[Level] =
      values.find(_.toString.equalsIgnoreCase((s).value))
