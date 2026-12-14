package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.SharedState

import java.time.Clock

final class InMemoryCandidateServiceSuite extends CandidateServiceContract:
  protected def withService[A](clock: Clock)(use: CandidateService => Granted.LibraryWrite ?=> A): A =
    use(CandidateService.InMemory(SharedState(CandidateService.State.empty), clock))(using
      Granted.LibraryWrite(Principal.Local)
    )
