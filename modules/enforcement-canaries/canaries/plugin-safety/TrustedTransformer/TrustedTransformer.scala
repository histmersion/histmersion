package com.histmersion
package plugins.fetchers

import io.scalaland.chimney.dsl.*

final class TrustedTransformer:
  def transform(value: Option[Int]): Option[Int] = value.into[Option[Int]].transform
