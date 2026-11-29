package com.histmersion

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

trait Newtype[A, C] extends RefinedType[A, C]

trait EnumWire[E]:
  self: RefinedType[String, Pure] =>

  def of[V](value: V)(using RefinedType.Mirror[V]): self.T = self(s"$value")

trait WireEnumValues[E]:
  def all: Array[E]
  def wire(e: E): WireEnumValues.Wire
  def fromWire(s: WireEnumValues.Wire): Option[E]

object WireEnumValues:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    def of[T](value: T)(using RefinedType.Mirror[T]): Wire = Wire(s"$value")
