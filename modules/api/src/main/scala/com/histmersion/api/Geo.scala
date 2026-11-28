package com.histmersion
package api

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Kernel)
object Geo:
  type Latitude = Latitude.T
  object Latitude extends Newtype[Double, Pure]:
    def ofLatLon(pair: collection.Seq[Double]): Latitude = Latitude(pair(0))
    def ofGeoJson(position: collection.Seq[Double]): Latitude = Latitude(position(1))
  type Longitude = Longitude.T
  object Longitude extends Newtype[Double, Pure]:
    def ofLatLon(pair: collection.Seq[Double]): Longitude = Longitude(pair(1))
    def ofGeoJson(position: collection.Seq[Double]): Longitude = Longitude(position(0))
