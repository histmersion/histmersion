package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.{Event, GeometryCodec}
import domain.kernel.time.Year
import util.database.SharedState

final class InMemoryPictureCatalogueSuite extends PictureCatalogueContract:
  protected def fixture[A](use: PictureCatalogueService => A): A =
    val event = Event(
      id = Event.Id("zz_event"),
      label = Event.Label("Event"),
      kind = Event.Kind("battle"),
      timeSpan = Event
        .TimeSpan(notBefore = Some(domain.kernel.time.Year(-100L)), notAfter = Some(domain.kernel.time.Year(-90L))),
      historicity = Event.Historicity.Attested,
      placeId = None,
      parentId = None,
      description = None,
      citekey = None,
      scale = Event.Scale("local"),
      scaleStated = Event.ScaleStated.Stated,
      tier = Event.Tier("catalogue"),
      precision = Event.Precision("year"),
      central = None,
      plusMinus = None,
      datingMethod = None,
      names = Vector.empty,
      catalogue = None,
      wikidata = Some(Event.Wikidata("Q123")),
      geometry = None,
      creator = None,
      createdAt = None
    )
    val state = CatalogueState(
      places = PictureCatalogueContract.sites.reverse
        .map(site =>
          site.id -> Place(
            site.id,
            site.label,
            site.kind,
            site.point.map(PlaceService.pointGeometry),
            if site.id == Place.Id("zz_unknown") then Place.Period(start = Some(Year(-1000L)), end = site.period.end)
            else site.period,
            startUnknown = if site.id == Place.Id("zz_unknown") then Place.StartUnknown(literal = true)
            else Place.StartUnknown(literal = false)
          )
        )
        .toMap,
      events = Map(event.id -> event),
      names = (PictureCatalogueContract.names.reverse ++ PictureCatalogueContract.names.headOption.toVector).map(name =>
        Place.Name(
          name.place,
          name.name,
          None,
          Place.Period(start = None, end = None),
          Place.Name.Manual(literal = false),
          Place.Name.ImportSource(""),
          Place.Name.ImportRef(""),
          None,
          None
        )
      ),
      links = PictureCatalogueContract.links.reverse.map(link =>
        Place.Link(
          link.place,
          link.scheme,
          link.externalId,
          link.relation,
          Place.Link.ImportSource(""),
          Place.Link.ImportRef(""),
          None
        )
      ),
      placements = Set("zz_src#2" -> Place.Id("zz_A"), "zz_src#1" -> Place.Id("zz_A"))
    )
    use(PictureCatalogueService.InMemory(SharedState(state), GeometryCodec()))
