package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

final class InMemoryAttemptServiceSuite extends AttemptServiceContract:
  protected def withServices[A](clock: Clock)(
      use: (WorklistService, AttemptService) => Granted.LibraryWrite ?=> A
  ): A =
    val worklist = WorklistService.InMemory(AtomicReference(WorklistService.State.empty), clock)
    use(worklist, AttemptService.InMemory(AtomicReference(Map.empty), worklist))(using
      Granted.LibraryWrite(Principal.Local)
    )
