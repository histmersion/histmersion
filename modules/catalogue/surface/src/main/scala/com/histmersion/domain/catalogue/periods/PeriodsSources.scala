package com.histmersion.domain.catalogue.periods

import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.domain.kernel.problem.Problems

final case class PeriodsSources(
    seedDocument: () => Either[Problems, PeriodsOperations.DatasetBody],
    download: PeriodsOperations.Source => Either[Problems, PeriodsOperations.DatasetBody],
    collections: Vector[PeriodsOperations.Collection]
)
