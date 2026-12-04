package com.histmersion.kernel.boundary.db

import com.augustnagro.magnum.DbCodec
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

object NewtypeDb:
  given column: [T, A] => (lift: Newtype.Lift[T, A, Pure], base: DbCodec[A]) => DbCodec[T] =
    base.biMap(raw => lift.carry(raw), newtype => lift.raw(newtype))
