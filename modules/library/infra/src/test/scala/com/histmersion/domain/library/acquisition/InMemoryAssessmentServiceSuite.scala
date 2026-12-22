package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.LibraryState
import domain.library.sources.{Samples, SourceService}
import util.database.{SharedMemory, SharedTransactor}

import java.time.Clock

final class InMemoryAssessmentServiceSuite extends AssessmentServiceContract:
  protected def withOwners[A](seeded: LibraryState, clock: Clock)(
      use: (SourceService, AssessmentService, SharedTransactor) => Granted.LibraryWrite ?=> A
  ): A =
    val memory = SharedMemory()
    val sources = SourceService.InMemory(memory.cell(seeded), Samples.site)
    use(sources, AssessmentService.InMemory(memory.cell(AssessmentService.State.empty), sources, clock), memory)(using
      Granted.LibraryWrite(Principal.Local)
    )
