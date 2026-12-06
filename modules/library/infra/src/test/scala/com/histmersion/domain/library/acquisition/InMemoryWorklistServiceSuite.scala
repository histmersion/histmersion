package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

final class InMemoryWorklistServiceSuite extends WorklistServiceContract:
  protected def withService[A](clock: Clock)(use: WorklistService => Granted.LibraryWrite ?=> A): A =
    use(WorklistService.InMemory(AtomicReference(WorklistService.State.empty), clock))(using
      Granted.LibraryWrite(Principal.Local)
    )
