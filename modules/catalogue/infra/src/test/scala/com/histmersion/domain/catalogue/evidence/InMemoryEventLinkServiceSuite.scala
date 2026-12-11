package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.{Event, GeometryCodec}

import java.util.concurrent.atomic.AtomicReference

final class InMemoryEventLinkServiceSuite extends EventLinkServiceContract:
  protected def withSeeded[A](use: EventLinkService => A): A =
    use(
      EventLinkService.InMemory(
        state = new AtomicReference(EvidenceSamples.state),
        geometry = GeometryCodec(),
        proximity = EvidenceSamples.proximity,
        naming = _ => Vector.empty,
        find = (_, _) => Vector.empty,
        titles = citekey =>
          Event.Citekey.rawOf(citekey) match
            case "zzvolc2004_ash"    => Some(Event.Candidate.Title.lifted("Ash over Zzport"))
            case "zzhill1990_battle" => Some(Event.Candidate.Title.lifted("Battle of Zzhill, 1290 BCE"))
            case _                   => None,
        weights = EvidenceSamples.weights
      )
    )
