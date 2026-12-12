package com.histmersion.domain.library.canary

import com.histmersion.api.kernel.Wording

final class Retry:
  def missing(wording: Wording[Int], problems: List[Int]): List[Int] =
    problems.map(problem => if wording.sentence(problem).startsWith("no") then 0 else 1)
