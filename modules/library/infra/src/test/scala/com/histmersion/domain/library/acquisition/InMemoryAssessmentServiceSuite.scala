package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.sources.{Samples, SourceService}
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

final class InMemoryAssessmentServiceSuite extends AssessmentServiceContract:
  protected def withService[A](seeded: LibraryState, clock: Clock)(
      use: AssessmentService => Granted.LibraryWrite ?=> A
  ): A =
    val sources = SourceService.InMemory(AtomicReference(seeded), Samples.site)
    use(AssessmentService.InMemory(AtomicReference(AssessmentService.State.empty), sources, clock))(using
      Granted.LibraryWrite(Principal.Local)
    )
