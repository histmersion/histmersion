package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.events.GeometryCodec
import domain.catalogue.places.{CatalogueState, FindingPlaces, Place}
import util.database.SharedState

import hearth.kindlings.optics.syntax.*

final class InMemoryFindingCheckServiceSuite extends FindingCheckServiceContract:
  protected def withServices[A](findings: Vector[FindingCheckServiceContract.Seed])(
      use: (GazetteerService, FindingCheckService) => A
  ): A =
    val state = SharedState(
      CatalogueState.empty
        .modify(_.findings)
        .setTo(
          findings.map(seed =>
            FindingPlaces.Finding(
              id = FindingPlaces.Finding.Id.lifted(seed.id),
              name = seed.name.map(Place.Name.Value.lifted),
              period = Some(seed.period),
              point = seed.at.map((lon, lat) => Place.Point(lat = Place.Lat.lifted(lat), lon = Place.Lon.lifted(lon)))
            )
          )
        )
    )
    use(GazetteerService.InMemory(state, site), FindingCheckService.InMemory(state, GeometryCodec(), settings))
