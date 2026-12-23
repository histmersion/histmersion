package com.histmersion
package domain.catalogue.places.refinement

import domain.catalogue.events.GeometryCodec
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{CatalogueState, Place, PlaceService}
import util.database.SharedState

final class InMemoryServiceSuite extends ServiceContract:
  protected def withService[A](use: (Service, PlaceService) => A): A =
    val places = Vector(
      Place(
        Place.Id("wikidata_q1"),
        Place.Label("Mapped"),
        importSource = Some(Place.ImportSource("wikidata")),
        properties = Some(Place.Properties("""{"class":"Q515"}"""))
      ),
      Place(Place.Id("wikidata_q2"), Place.Label("Unmapped"), importSource = Some(Place.ImportSource("wikidata"))),
      Place(Place.Id("wikidata_q3"), Place.Label("Foreign"), importSource = Some(Place.ImportSource("geonames"))),
      Place(Place.Id("wikidata_q0"), Place.Label("Invalid"), importSource = Some(Place.ImportSource("wikidata"))),
      Place(Place.Id("wikidata_q5"), Place.Label("Empty claims"), importSource = Some(Place.ImportSource("wikidata")))
    )
    val state = SharedState(
      CatalogueState(
        places = places.map(place => place.id -> place).toMap,
        placements = Set(
          "zz_refine1" -> Place.Id("wikidata_q1"),
          "zz_refine3" -> Place.Id("wikidata_q3"),
          "zz_refine0" -> Place.Id("wikidata_q0")
        ),
        mediaSites = Set(Place.Id("wikidata_q5"))
      )
    )
    use(
      Service.InMemory(state),
      PlaceService.InMemory(
        state,
        GeometryCodec(),
        GazetteerService.ToleranceKm(10.0),
        candidates = Place.Search.Candidates(200)
      )
    )
