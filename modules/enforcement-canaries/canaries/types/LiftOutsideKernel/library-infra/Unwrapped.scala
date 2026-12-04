package com.histmersion.domain.library.canary

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final class Unwrapped:
  def text(title: Title): String = summon[Newtype.Lift[Title, String, Pure]].raw(title)
