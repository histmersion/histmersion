package com.histmersion
package kernel.boundary.cli

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import org.rogach.scallop.ValueConverter

object NewtypeCli:
  given converter: [T, A] => (lift: Newtype.Lift[T, A, Pure], base: ValueConverter[A]) => ValueConverter[T] =
    base.map(raw => lift.carry(raw))

  extension [T](value: T)(using lift: Newtype.Lift[T, String, ?]) def spelled: String = lift.raw(value)

  extension [T](value: T)(using lift: Newtype.Lift[T, Long, ?]) def number: Long = lift.raw(value)
