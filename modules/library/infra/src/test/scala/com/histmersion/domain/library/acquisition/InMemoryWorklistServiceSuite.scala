package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.{SharedMemory, SharedTransactor}

import java.time.Clock

final class InMemoryWorklistServiceSuite extends WorklistServiceContract:
  protected def withService[A](clock: Clock)(use: WorklistService => Granted.LibraryWrite ?=> A): A =
    withOwners(clock)((first, _, _) => use(first))

  protected def withOwners[A](clock: Clock)(
      use: (WorklistService, WorklistService, SharedTransactor) => Granted.LibraryWrite ?=> A
  ): A =
    val memory = SharedMemory()
    val state = memory.cell(WorklistService.State.empty)
    use(WorklistService.InMemory(state, clock), WorklistService.InMemory(state, clock), memory)(using
      Granted.LibraryWrite(Principal.Local)
    )
