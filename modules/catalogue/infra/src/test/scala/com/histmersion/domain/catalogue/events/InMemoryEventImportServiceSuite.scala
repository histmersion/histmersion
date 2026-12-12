package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.{EventLinkService, EvidenceSamples}
import domain.catalogue.places.CatalogueState

import util.runtime.Live

import java.util.concurrent.atomic.AtomicReference

final class InMemoryEventImportServiceSuite extends EventImportServiceContract:
  private def env(state: CatalogueState, reader: ScriptedReader): Env =
    val ref = new AtomicReference(state)
    val links = EventLinkService.InMemory(
      state = ref,
      geometry = GeometryCodec(),
      proximity = EvidenceSamples.proximity,
      titles = citekey =>
        Event.Citekey.rawOf(citekey) match
          case "zzvolc2004_ash"    => Some(Event.Candidate.Title.lifted("Ash over Zzport"))
          case "zzhill1990_battle" => Some(Event.Candidate.Title.lifted("Battle of Zzhill, 1290 BCE"))
          case _                   => None,
      settings = Live.fixed(EvidenceSamples.linkSettings)
    )
    Env(
      imports = EventImportService.InMemory(
        state = ref,
        reader = reader.reader,
        catalogues = catalogues,
        links = links,
        sources = Event.Query.SourceFilter.none
      ),
      events = EventService.InMemory(
        state = ref,
        geometry = GeometryCodec(),
        proximity = EvidenceSamples.proximity,
        catalogues = catalogues
      ),
      links = links,
      reader = reader,
      parts = new PartsProbe:
        def partsOf(provider: String): Map[String, Int] =
          ref.get().importParts.getOrElse(provider, Map.empty)
    )

  protected def withServices[A](use: Env => A): A =
    use(env(CatalogueState.empty, new ScriptedReader))

  protected def withFindings[A](use: Env => A): A =
    use(env(EvidenceSamples.state, new ScriptedReader))
