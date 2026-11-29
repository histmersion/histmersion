package com.histmersion
package domain.catalogue.events

import io.github.iltotore.iron.constraint.any.Pure

type GeoTolerance = GeoTolerance.T

object GeoTolerance extends Newtype[Double, Pure]
