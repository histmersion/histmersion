package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.LibraryState
import domain.library.sources.{Samples, SourceService}
import util.database.SharedState

import java.time.Clock

final class InMemoryAssessmentServiceSuite extends AssessmentServiceContract:
  protected def withService[A](seeded: LibraryState, clock: Clock)(
      use: AssessmentService => Granted.LibraryWrite ?=> A
  ): A =
    val sources = SourceService.InMemory(SharedState(seeded), Samples.site)
    use(AssessmentService.InMemory(SharedState(AssessmentService.State.empty), sources, clock))(using
      Granted.LibraryWrite(Principal.Local)
    )
