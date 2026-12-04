package com.histmersion.domain.library.canary

import com.histmersion.api.kernel.Wording

final class Retry:
  def missing(wording: Wording[Int]): Int =
    if wording.sentence(1).startsWith("no") then 0 else 1
