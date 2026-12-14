package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.SharedState

import java.time.Clock

final class InMemoryWorklistServiceSuite extends WorklistServiceContract:
  protected def withService[A](clock: Clock)(use: WorklistService => Granted.LibraryWrite ?=> A): A =
    use(WorklistService.InMemory(SharedState(WorklistService.State.empty), clock))(using
      Granted.LibraryWrite(Principal.Local)
    )
