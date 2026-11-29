package com.histmersion
package domain.catalogue

import com.histmersion.util.text.Toponym
import io.github.iltotore.iron.constraint.any.Pure

object Geocode:
  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    def of(s: String): Key = Key(Toponym.key(s))
