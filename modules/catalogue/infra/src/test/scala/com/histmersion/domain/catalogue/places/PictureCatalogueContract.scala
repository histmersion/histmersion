package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.kernel.time.Year

import munit.FunSuite

abstract class PictureCatalogueContract extends FunSuite:
  protected def fixture[A](use: PictureCatalogueService => A): A

  test("snapshot retains unmapped places, open periods and event Wikidata"):
    fixture { service =>
      val snapshot = service.snapshot.toOption.get
      assertEquals(snapshot.places, PictureCatalogueContract.sites)
      assertEquals(
        snapshot.events,
        Vector(
          PictureCatalogue.Occurrence(
            Event.Id("zz_event"),
            Event.Label("Event"),
            Some(Event.Wikidata("Q123")),
            Place.Period(start = Some(Year(-100L)), end = Some(Year(-90L)))
          )
        )
      )
    }

  test("names, exact and nonexact links and placements have total code-point order"):
    fixture { service =>
      val snapshot = service.snapshot.toOption.get
      assertEquals(snapshot.names, PictureCatalogueContract.names)
      assertEquals(snapshot.links, PictureCatalogueContract.links)
      assertEquals(snapshot.placements, PictureCatalogueContract.placements)
    }

  test("a snapshot reads current state repeatedly without mutating it"):
    fixture { service =>
      assertEquals(service.snapshot, service.snapshot)
    }

object PictureCatalogueContract:
  def sites: Vector[PictureCatalogue.Site] = Vector(
    PictureCatalogue.Site(
      Place.Id("zz_A"),
      Place.Label("A"),
      Place.Kind("site"),
      Place.Period(start = Some(Year(-200L)), end = Some(Year(-100L))),
      Some(Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.0)))
    ),
    PictureCatalogue
      .Site(Place.Id("zz_a"), Place.Label("a"), Place.Kind("region"), Place.Period(start = None, end = None), None),
    PictureCatalogue.Site(
      Place.Id("zz_unknown"),
      Place.Label("Unknown start"),
      Place.Kind("site"),
      Place.Period(start = None, end = Some(Year(-100L))),
      None
    ),
    PictureCatalogue
      .Site(
        Place.Id("zz_\ue000"),
        Place.Label("Private"),
        Place.Kind("site"),
        Place.Period(start = None, end = None),
        None
      ),
    PictureCatalogue.Site(
      Place.Id("zz_\ud800\udc00"),
      Place.Label("Supplementary"),
      Place.Kind("feature"),
      Place.Period(start = None, end = None),
      None
    )
  )
  def names: Vector[PictureCatalogue.Name] = Vector(
    PictureCatalogue.Name(Place.Id("zz_A"), Place.Name.Value("A")),
    PictureCatalogue.Name(Place.Id("zz_A"), Place.Name.Value("a")),
    PictureCatalogue.Name(Place.Id("zz_A"), Place.Name.Value("é")),
    PictureCatalogue.Name(Place.Id("zz_A"), Place.Name.Value("\ue000")),
    PictureCatalogue.Name(Place.Id("zz_A"), Place.Name.Value("\ud800\udc00"))
  )
  def links: Vector[PictureCatalogue.Link] = Vector(
    PictureCatalogue.Link(
      Place.Id("zz_A"),
      Place.Link.Scheme("pleiades"),
      Place.Link.ExternalId("123"),
      Place.Link.Relation("exact_match")
    ),
    PictureCatalogue.Link(
      Place.Id("zz_A"),
      Place.Link.Scheme("wikidata"),
      Place.Link.ExternalId("Q123"),
      Place.Link.Relation("exact_match")
    ),
    PictureCatalogue.Link(
      Place.Id("zz_a"),
      Place.Link.Scheme("wikidata"),
      Place.Link.ExternalId("Q456"),
      Place.Link.Relation("see_also")
    )
  )
  def placements: Vector[PictureCatalogue.Placement] = Vector(
    PictureCatalogue.Placement(Place.Id("zz_A"), FindingPlaces.Finding.Id("zz_src#1")),
    PictureCatalogue.Placement(Place.Id("zz_A"), FindingPlaces.Finding.Id("zz_src#2"))
  )
