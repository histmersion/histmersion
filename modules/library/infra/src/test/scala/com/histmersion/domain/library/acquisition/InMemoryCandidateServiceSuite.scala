package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

final class InMemoryCandidateServiceSuite extends CandidateServiceContract:
  protected def withService[A](clock: Clock)(use: CandidateService => Granted.LibraryWrite ?=> A): A =
    use(CandidateService.InMemory(AtomicReference(CandidateService.State.empty), clock))(using
      Granted.LibraryWrite(Principal.Local)
    )
