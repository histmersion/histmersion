package com.histmersion
package domain.catalogue.evidence

import util.database.SharedState

final class InMemoryAttestationServiceSuite extends AttestationServiceContract:
  protected def withSeeded[A](use: AttestationService => A): A =
    use(AttestationService.InMemory(state = new SharedState(EvidenceSamples.state)))
