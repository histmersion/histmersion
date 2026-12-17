package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.GeometryCodec
import util.database.SharedState

import hearth.kindlings.optics.syntax.*

final class InMemoryPlaceCheckServiceSuite extends PlaceCheckServiceContract:
  protected def withService[A](places: Vector[PlaceCheckServiceContract.Seed])(use: PlaceCheckService => A): A =
    val state = SharedState(
      CatalogueState.empty
        .modify(_.places)
        .setTo(
          places
            .map(seed =>
              Place.Id.lifted(seed.id) -> Place(
                id = Place.Id.lifted(seed.id),
                label = Place.Label.lifted(seed.label),
                kind = Place.Kind.lifted(seed.kind),
                geometry = Some(Place.Geometry("""{"type":"Point","coordinates":[10.3,10.3]}""")),
                properties = seed.properties.map(Place.Properties.lifted),
                importSource = seed.source.map(Place.ImportSource.lifted)
              )
            )
            .toMap
        )
    )
    use(PlaceCheckService.InMemory(state, GeometryCodec(), settings))
