package com.histmersion
package api.catalogue

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

type Longitude = Longitude.T

object Longitude extends Newtype[Double, Pure]
