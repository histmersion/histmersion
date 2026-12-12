package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.CatalogueState
import util.identity.Ids

import hearth.kindlings.optics.syntax.*

import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final class InMemoryEventServiceSuite extends EventServiceContract:
  protected def withService[A](use: EventService => A): A =
    use(
      EventService.InMemory(
        state = new AtomicReference(CatalogueState.empty),
        geometry = GeometryCodec(),
        proximity = proximity,
        clock = clock,
        ids = Ids(clock, Random(17)),
        catalogues = catalogues
      )
    )

  protected def withSeeded[A](use: EventService => A): A =
    use(seeded(seededState))

  protected def withRelations[A](use: EventService => A): A = use(seeded(relationState))

  protected def withLiteral[A](use: EventService => A): A =
    use(seeded(seededState.modify(_.events).using(_.updated(literal.id, literal))))

  protected def withUndated[A](use: EventService => A): A =
    use(seeded(seededState.modify(_.events).using(_.updated(undated.id, undated))))

  protected def withFindings[A](use: EventService => A): A =
    use(seeded(seededState.modify(_.eventFindings).setTo(locatedFindings)))

  protected def withOutlines[A](use: EventService => A): A =
    use(
      seeded(
        seededState
          .modify(_.places)
          .using(_.updated(outlinePlace.id, outlinePlace))
          .modify(_.clippedPlaceGeometry)
          .using(_.updated(outlinePlace.id, clippedOutline))
          .modify(_.events)
          .using(
            _.updated(outlineEvent.id, outlineEvent)
              .updated(zzWar.id, zzWar.modify(_.placeId).setTo(Some(outlinePlace.id)))
          )
      )
    )

  private def seeded(state: CatalogueState): EventService =
    EventService.InMemory(
      state = new AtomicReference(state),
      geometry = GeometryCodec(),
      proximity = proximity,
      clock = clock,
      ids = Ids(clock, Random(19)),
      catalogues = catalogues,
      sources = q => EventServiceContract.sourceKeysOf(q),
      source = ck => EventServiceContract.sourceTitles.get(Event.Citekey.rawOf(ck))
    )
