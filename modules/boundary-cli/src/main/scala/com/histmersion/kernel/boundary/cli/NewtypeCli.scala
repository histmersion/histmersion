package com.histmersion.kernel.boundary.cli

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import org.rogach.scallop.ValueConverter

object NewtypeCli:
  given converter: [T, A] => (lift: Newtype.Lift[T, A, Pure], base: ValueConverter[A]) => ValueConverter[T] =
    base.map(raw => lift.carry(raw))
