package com.histmersion.domain.kernel.geo

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.numeric.Interval

type Longitude = Longitude.T

object Longitude extends Newtype[Double, Interval.Closed[-180.0, 180.0]]
