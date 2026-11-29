package com.histmersion
package fixture

import io.github.iltotore.iron.RefinedType
import io.github.iltotore.iron.constraint.any.Pure

object Kinds:
  type Clock = Clock.T
  object Clock extends Newtype[String, Pure]:
    def of[T](value: T)(using RefinedType.Mirror[T] { type BaseType = String }): Clock = Clock(s"$value")
  type Other = Other.T
  object Other extends Newtype[String, Pure]

type UpdatedAt = UpdatedAt.T
object UpdatedAt extends Newtype[String, Pure]

object Uses:
  def clock(at: UpdatedAt): Kinds.Clock = Kinds.Clock(at.value)
  def maybe(at: Option[UpdatedAt]): Option[Kinds.Clock] = at.map(a => Kinds.Clock(a.value))
  def other(at: UpdatedAt): Kinds.Other = Kinds.Other(at.value)
  def literal: Kinds.Clock = Kinds.Clock("2026")
