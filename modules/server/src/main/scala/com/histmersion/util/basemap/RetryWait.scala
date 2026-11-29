package com.histmersion
package util.basemap

import io.github.iltotore.iron.constraint.any.Pure

final case class RetryWait(ms: RetryWait.Ms, asked: RangeHttp.StatusCode)

object RetryWait:
  type Ms = Ms.T
  object Ms extends Newtype[Long, Pure]
