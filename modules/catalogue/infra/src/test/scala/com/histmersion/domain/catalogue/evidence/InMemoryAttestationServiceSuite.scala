package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.catalogue.places.Place

import java.util.concurrent.atomic.AtomicReference

final class InMemoryAttestationServiceSuite extends AttestationServiceContract:
  protected def withSeeded[A](use: AttestationService => A): A =
    use(
      AttestationService.InMemory(
        state = new AtomicReference(EvidenceSamples.state),
        sources = citekey =>
          Event.Citekey.rawOf(citekey) match
            case "zzold_ash"                 => Some(Event.Citekey.lifted("zzvolc2004_ash"))
            case "zzhill1990_battle"         => Some(citekey)
            case "zzvolc2004_ash"            => Some(citekey)
            case _                           => None,
        placeAlias = alias =>
          Place.Id.rawOf(alias) match
            case "zz_old_hill" => Some(Place.Id.lifted("zz_hill"))
            case _              => None,
        eventAlias = alias =>
          Event.Id.rawOf(alias) match
            case "zz_ash" => Some(Event.Id.lifted("gvp_13879"))
            case _        => None
      )
    )
