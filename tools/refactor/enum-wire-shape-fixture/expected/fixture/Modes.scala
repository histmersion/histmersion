package com.histmersion
package fixture

import io.github.iltotore.iron.constraint.any.Pure

enum Mode(val wire: Mode.Wire):
  case Draft extends Mode(Mode.Wire("draft"))

object Mode:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure], EnumWire[Mode]:
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))

  def parse(s: Wire): Option[Mode] = values.find(_.wire == s.normalised)
  given WireEnumValues[Mode]:
    def all: Array[Mode] = values
    def wire(e: Mode): WireEnumValues.Wire = WireEnumValues.Wire.of(e.wire)
    def fromWire(s: WireEnumValues.Wire): Option[Mode] = parse(Wire.of(s))

enum Shelf(val wire: Shelf.Wire):
  case Top extends Shelf(Shelf.Wire("top"))

object Shelf:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure], EnumWire[Shelf]:
    val Default: Wire = Wire("top")
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase)

  def parse(s: Wire): Option[Shelf] = values.find(_.wire == s.normalised)
  given WireEnumValues[Shelf]:
    def all: Array[Shelf] = values
    def wire(e: Shelf): WireEnumValues.Wire = WireEnumValues.Wire.of(e.wire)
    def fromWire(s: WireEnumValues.Wire): Option[Shelf] = values.find(_.wire == Wire.of(s).normalised)

enum Kind:
  case One, Two

object Kind:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure], EnumWire[Kind]:
    extension (wire: Wire) def trimmed: Wire = Wire(wire.value.trim)
    extension (wire: Wire) def lowered: Wire = Wire(wire.value.toLowerCase)

  def wireOf(k: Kind): Wire = k match
    case One => Wire("one")
    case Two => Wire("two")
  def fromWire(s: Wire): Option[Kind] = values.find(k => wireOf(k) == s.lowered)
  given WireEnumValues[Kind]:
    def all: Array[Kind] = values
    def wire(e: Kind): WireEnumValues.Wire = WireEnumValues.Wire.of(wireOf(e))
    def fromWire(s: WireEnumValues.Wire): Option[Kind] = values.find(k => wireOf(k) == Wire.of(s).trimmed)

enum Clash(val wire: Clash.Wire):
  case Only extends Clash(Clash.Wire("only"))

object Clash:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))

  given WireEnumValues[Clash]:
    def all: Array[Clash] = values
    def wire(e: Clash): WireEnumValues.Wire = WireEnumValues.Wire((e.wire).value)
    def fromWire(s: WireEnumValues.Wire): Option[Clash] = values.find(_.wire == Wire((s).value.trim.toLowerCase))
