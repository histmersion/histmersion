package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.GeometryCodec
import util.database.SharedState

final class InMemoryPictureEquivalentsSuite extends PictureEquivalentsContract:
  protected def fixture[A](use: PictureEquivalentsService => A): A =
    val state = CatalogueState(
      places = PictureEquivalentsContract.sites.reverse
        .map(site => site.id -> Place(site.id, site.label, Place.Kind("site"), Some(site.geometry)))
        .toMap,
      aliases = Map(Place.Alias.Alias("wikidata_q9") -> Place.Id("zz_site")),
      links = Vector(
        Place.Link(
          Place.Id("zz_A"),
          Place.Link.Scheme("wikidata"),
          Place.Link.ExternalId("Q2"),
          Place.Link.Relation("exact_match"),
          Place.Link.ImportSource("fixture"),
          Place.Link.ImportRef("fixture"),
          None
        ),
        Place.Link(
          Place.Id("zz_é"),
          Place.Link.Scheme("wikidata"),
          Place.Link.ExternalId("Q10"),
          Place.Link.Relation("exact_match"),
          Place.Link.ImportSource("fixture"),
          Place.Link.ImportRef("fixture"),
          None
        ),
        Place.Link(
          Place.Id("zz_site"),
          Place.Link.Scheme("wikidata"),
          Place.Link.ExternalId("Q999"),
          Place.Link.Relation("related"),
          Place.Link.ImportSource("fixture"),
          Place.Link.ImportRef("fixture"),
          None
        )
      )
    )
    use(PictureEquivalentsService.InMemory(SharedState(state), GeometryCodec()))
