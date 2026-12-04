package com.histmersion.domain.kernel.time

import com.histmersion.kernel.verified.time.AstronomicalYear
import io.github.iltotore.iron.{Constraint, RuntimeConstraint}

final class Historical

object Historical:
  inline given compileTime: Constraint[Long, Historical]:
    override inline def test(inline value: Long): Boolean =
      value != 0L && value >= AstronomicalYear.Earliest && value <= AstronomicalYear.Latest
    override inline def message: String = "a historical year: never 0, within the earliest and the latest year"

  given runTime: RuntimeConstraint[Long, Historical] =
    RuntimeConstraint[Long, Historical](
      AstronomicalYear.isHistorical,
      "a historical year: never 0, within the earliest and the latest year"
    )
