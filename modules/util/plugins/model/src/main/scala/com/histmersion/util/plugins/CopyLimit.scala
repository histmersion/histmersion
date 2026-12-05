package com.histmersion.util.plugins

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type CopyLimit = CopyLimit.T

object CopyLimit extends Newtype[Long, Pure]
