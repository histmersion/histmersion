package com.histmersion.api.kernel.operation

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Rationale = Rationale.T

object Rationale extends Newtype[String, Pure]
