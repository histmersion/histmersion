package com.histmersion.util.database

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

object Writes:
  type Outstanding = Outstanding.T
  object Outstanding extends Newtype[Int, Pure]:
    private[database] def counted(writes: Int): Outstanding = carry(writes)
