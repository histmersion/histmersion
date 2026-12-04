package com.histmersion.util.database

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

object Schema:
  type Version = Version.T
  object Version extends Newtype[String, Pure]:
    private[database] def written(text: String): Version = carry(text)
