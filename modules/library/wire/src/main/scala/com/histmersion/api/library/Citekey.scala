package com.histmersion.api.library

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Citekey = Citekey.T
object Citekey extends Newtype[String, Pure]
