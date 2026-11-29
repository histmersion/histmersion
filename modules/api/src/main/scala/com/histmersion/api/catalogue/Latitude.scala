package com.histmersion
package api.catalogue

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

type Latitude = Latitude.T

object Latitude extends Newtype[Double, Pure]
