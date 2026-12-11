package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.{EventService, GeometryCodec}

import java.util.concurrent.atomic.AtomicReference

final class InMemoryLeadServiceSuite extends LeadServiceContract:
  protected def withSeeded[A](use: (EventService, LeadService) => A): A =
    val state = new AtomicReference(EvidenceSamples.state)
    val events = EventService.InMemory(
      state = state,
      geometry = GeometryCodec(),
      proximity = EvidenceSamples.proximity
    )
    use(events, LeadService.InMemory(state = state, geometry = GeometryCodec(), proximity = EvidenceSamples.proximity))
