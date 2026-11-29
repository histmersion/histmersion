package com.histmersion
package fixture

import io.github.iltotore.iron.constraint.any.Pure

trait WireEnumValues[E]:
  def all: Array[E]
  def wire(e: E): WireEnumValues.Wire
  def fromWire(s: WireEnumValues.Wire): Option[E]

object WireEnumValues:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

enum Mode(val wire: Mode.Wire):
  case Draft extends Mode(Mode.Wire("draft"))
  case Final extends Mode(Mode.Wire("final"))

object Mode:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase)
    extension (wire: Wire) def enumWire: WireEnumValues.Wire = WireEnumValues.Wire(wire.value)

  def parse(s: Wire): Option[Mode] = values.find(_.wire == s.normalised)
  given WireEnumValues[Mode]:
    def all: Array[Mode] = values
    def wire(e: Mode): WireEnumValues.Wire = e.wire.enumWire
    def fromWire(s: WireEnumValues.Wire): Option[Mode] = parse(Wire((s).value))

enum Kind(val wire: Kind.Wire):
  case One extends Kind(Kind.Wire("one"))

object Kind:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    extension (wire: Wire) def trimmed: Wire = Wire(wire.value.trim)

  def parse(s: Wire): Option[Kind] = values.find(_.wire == s.trimmed)

enum Shape(val wire: Shape.Wire):
  case Round extends Shape(Shape.Wire("round"))

object Shape:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    val Default: Wire = Wire("round")

  def parse(s: Wire): Option[Shape] = values.find(_.wire == Wire((s).value.trim))
