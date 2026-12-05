package com.histmersion.kernel.boundary.http

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

object Fields:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Token = Token.T
  object Token extends Newtype[String, Pure]
