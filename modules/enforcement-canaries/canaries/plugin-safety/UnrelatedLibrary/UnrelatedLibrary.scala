package com.histmersion
package plugins.fetchers

import org.scalacheck.Gen

final class UnrelatedLibrary:
  def read(value: Int): Gen[Int] = Gen.const(value)
