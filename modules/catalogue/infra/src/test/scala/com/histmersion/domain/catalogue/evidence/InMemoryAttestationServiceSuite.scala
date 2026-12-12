package com.histmersion
package domain.catalogue.evidence

import java.util.concurrent.atomic.AtomicReference

final class InMemoryAttestationServiceSuite extends AttestationServiceContract:
  protected def withSeeded[A](use: AttestationService => A): A =
    use(AttestationService.InMemory(state = new AtomicReference(EvidenceSamples.state)))
