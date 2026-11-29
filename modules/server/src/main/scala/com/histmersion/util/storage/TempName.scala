package com.histmersion
package util.storage

import io.github.iltotore.iron.constraint.any.Pure

enum TempName derives CanEqual:
  case Fixed

  case Unique

  case Suffixed(suffix: TempName.Suffixed.Suffix)

object TempName:
  object Suffixed:
    type Suffix = Suffix.T
    object Suffix extends Newtype[String, Pure]
