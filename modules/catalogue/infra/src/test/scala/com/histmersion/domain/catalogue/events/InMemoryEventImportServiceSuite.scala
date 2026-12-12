package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.{EventLinkService, EvidenceSamples, TestPassageSource}
import domain.catalogue.places.CatalogueState
import util.identity.Ids
import util.runtime.Live

import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final class InMemoryEventImportServiceSuite extends EventImportServiceContract:
  protected def withEnv[A](use: Env => A): A =
    val state = new AtomicReference(CatalogueState.empty)
    use(
      Env(
        store = EventImportService.InMemory(
          state = state,
          geometry = GeometryCodec(),
          clock = clock,
          ids = Ids(clock, Random(11)),
          catalogues = catalogues
        ),
        events = EventService.InMemory(
          state = state,
          geometry = GeometryCodec(),
          proximity = EvidenceSamples.proximity,
          clock = clock,
          ids = Ids(clock, Random(13)),
          catalogues = catalogues
        ),
        links = EventLinkService.InMemory(
          state = state,
          geometry = GeometryCodec(),
          find = TestPassageSource.found,
          settings = Live.fixed(EvidenceSamples.linkSettings)
        )
      )
    )
