package com.histmersion.api.kernel.time

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Year = Year.T

object Year extends Newtype[Long, Pure]
