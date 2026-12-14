package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.{Event, GeometryCodec}
import domain.catalogue.places.CatalogueState
import util.database.SharedState
import util.runtime.Live

import java.util.concurrent.atomic.AtomicReference

final class InMemoryEventLinkServiceSuite extends EventLinkServiceContract:
  private def service(
      state: SharedState[CatalogueState],
      settings: Live[EventLinkService.Settings] = Live.fixed(EvidenceSamples.linkSettings),
      sources: Event.Query -> Option[Vector[Event.Citekey]] = _ => None
  ): EventLinkService =
    EventLinkService.InMemory(
      state = state,
      geometry = GeometryCodec(),
      sources = sources,
      naming = _ => Vector.empty,
      find = TestPassageSource.found,
      titles = citekey =>
        Event.Citekey.rawOf(citekey) match
          case "zzvolc2004_ash"    => Some(Event.Candidate.Title.lifted("Ash over Zzport"))
          case "zzhill1990_battle" => Some(Event.Candidate.Title.lifted("Battle of Zzhill, 1290 BCE"))
          case _                   => None,
      settings = settings
    )

  protected def withSeeded[A](use: EventLinkService => A): A =
    use(service(new SharedState(EvidenceSamples.state)))

  protected def withAttesting[A](use: EventLinkService => A): A =
    use(service(new SharedState(EvidenceSamples.state)))

  protected def withFiltered[A](use: EventLinkService => A): A =
    use(
      service(
        new SharedState(EvidenceSamples.state),
        sources = query => EvidenceSamples.filtered(query.filter)
      )
    )

  protected def withLiveSettings[A](
      use: (EventLinkService, AtomicReference[EventLinkService.Settings]) => A
  ): A =
    val state = new SharedState(EvidenceSamples.state)
    val settings = new AtomicReference(EvidenceSamples.linkSettings)
    val live = new Live[EventLinkService.Settings]:
      def current: EventLinkService.Settings = settings.get()
    use(service(state, live), settings)
