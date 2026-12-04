package com.histmersion.domain.kernel.geo

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.numeric.Interval

type Latitude = Latitude.T

object Latitude extends Newtype[Double, Interval.Closed[-90.0, 90.0]]
