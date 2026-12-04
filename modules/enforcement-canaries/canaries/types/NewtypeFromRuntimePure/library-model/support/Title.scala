package com.histmersion.domain.library.canary

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Title = Title.T
object Title extends Newtype[String, Pure]
