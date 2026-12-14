package com.histmersion
package plugins.fetchers

import io.scalaland.chimney.partial.Result

final class UnlistedChimney:
  def read(value: Int): Result[Int] = Result.fromValue(value)
