package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.{EventLinkService, EvidenceSamples, TestPassageSource}
import domain.catalogue.places.CatalogueState
import util.database.SharedState
import util.identity.Ids
import util.runtime.Live

import java.util.Random

final class InMemoryEventImportServiceSuite extends EventImportServiceContract:
  protected def withEnv[A](use: Env => A): A =
    val state = new SharedState(CatalogueState.empty)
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
