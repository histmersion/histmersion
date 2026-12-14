package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.SharedState

import java.time.Clock

final class InMemoryAttemptServiceSuite extends AttemptServiceContract:
  protected def withServices[A](clock: Clock)(
      use: (WorklistService, AttemptService) => Granted.LibraryWrite ?=> A
  ): A =
    val worklist = WorklistService.InMemory(SharedState(WorklistService.State.empty), clock)
    use(worklist, AttemptService.InMemory(SharedState(Map.empty), worklist))(using
      Granted.LibraryWrite(Principal.Local)
    )
