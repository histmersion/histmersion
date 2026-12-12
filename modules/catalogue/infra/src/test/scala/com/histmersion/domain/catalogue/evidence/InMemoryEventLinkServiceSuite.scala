package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.{Event, GeometryCodec}
import domain.catalogue.places.{CatalogueState, Place}
import util.runtime.Live

import java.util.concurrent.atomic.AtomicReference

final class InMemoryEventLinkServiceSuite extends EventLinkServiceContract:
  private def service(
      state: AtomicReference[CatalogueState],
      attester: EventLinkService.Attester,
      settings: Live[EventLinkService.Settings] = Live.fixed(EvidenceSamples.linkSettings)
  ): EventLinkService =
    EventLinkService.InMemory(
      state = state,
      geometry = GeometryCodec(),
      proximity = EvidenceSamples.proximity,
      naming = _ => Vector.empty,
      find = (_, _) => Vector.empty,
      titles = citekey =>
        Event.Citekey.rawOf(citekey) match
          case "zzvolc2004_ash"    => Some(Event.Candidate.Title.lifted("Ash over Zzport"))
          case "zzhill1990_battle" => Some(Event.Candidate.Title.lifted("Battle of Zzhill, 1290 BCE"))
          case _                   => None,
      settings = settings,
      attester = attester
    )

  private def attester(state: AtomicReference[CatalogueState]): EventLinkService.Attester =
    EventLinkService.Attester.of(
      AttestationService.InMemory(
        state = state,
        sources = citekey =>
          Event.Citekey.rawOf(citekey) match
            case "zzold_ash"         => Some(Event.Citekey.lifted("zzvolc2004_ash"))
            case "zzhill1990_battle" => Some(citekey)
            case "zzvolc2004_ash"    => Some(citekey)
            case _                   => None,
        placeAlias = alias =>
          Place.Id.rawOf(alias) match
            case "zz_old_hill" => Some(Place.Id.lifted("zz_hill"))
            case _             => None,
        eventAlias = alias =>
          Event.Id.rawOf(alias) match
            case "zz_ash" => Some(Event.Id.lifted("gvp_13879"))
            case _        => None
      )
    )

  protected def withSeeded[A](use: EventLinkService => A): A =
    use(service(new AtomicReference(EvidenceSamples.state), EventLinkService.Attester.none))

  protected def withAttesting[A](use: EventLinkService => A): A =
    val state = new AtomicReference(EvidenceSamples.state)
    use(service(state, attester(state)))

  protected def withLiveSettings[A](
      use: (EventLinkService, AtomicReference[EventLinkService.Settings]) => A
  ): A =
    val state = new AtomicReference(EvidenceSamples.state)
    val settings = new AtomicReference(EvidenceSamples.linkSettings)
    val live = new Live[EventLinkService.Settings]:
      def current: EventLinkService.Settings = settings.get()
    use(service(state, EventLinkService.Attester.none, live), settings)
