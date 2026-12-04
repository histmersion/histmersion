package com.histmersion.api.library.canary

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.numeric.Positive

object Count extends Newtype[Int, Positive]
