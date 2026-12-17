package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.places.{FindingPlaces, Place}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year

import munit.FunSuite

abstract class FindingCheckServiceContract extends FunSuite:
  protected def withServices[A](findings: Vector[FindingCheckServiceContract.Seed])(
      use: (GazetteerService, FindingCheckService) => A
  ): A

  protected def settings: FindingCheck.Settings =
    FindingCheck.Settings(
      placeholderMin = Geocode.PlaceholderMin.lifted(4),
      repairKm = FindingCheck.Km.lifted(100.0),
      tolerance = GazetteerService.ToleranceKm.lifted(10.0)
    )

  protected def site: GazetteerService.Site =
    GazetteerService.Site(
      placeholderMin = Geocode.PlaceholderMin.lifted(4),
      openStartWindowYears = Gazetteer.WindowYears.lifted(0),
      pointAreaKinds = Set.empty,
      batch = GazetteerService.BatchSize.lifted(500)
    )

  private def point(lon: Double, lat: Double): String = s"""{"type":"Point","coordinates":[$lon,$lat]}"""

  private def record(id: String, label: String, kind: String, geom: String): Gazetteer.GazRecord =
    Gazetteer.GazRecord(
      ref = Gazetteer.GazRecord.Ref.lifted(s"zx:$id"),
      own = None,
      placeId = Place.Id.lifted(id),
      label = Gazetteer.GazRecord.Label.lifted(label),
      kind = Gazetteer.GazRecord.Kind.lifted(kind),
      geometry = Some(Gazetteer.GazGeometry.GeoJson(Gazetteer.GazGeometry.GeoJson.Text.lifted(geom))),
      span = Place.Period(start = None, end = None),
      names = Vector.empty,
      links = Vector.empty,
      relations = Vector.empty,
      source = None,
      properties = None,
      descriptions = Vector.empty,
      itemClass = None
    )

  private def places: Vector[Gazetteer.GazRecord] =
    (1 to 4).toVector.map(i =>
      record(
        id = s"zx_pt$i",
        label = if i == 1 then "Zxville" else s"Zxpoint $i",
        kind = "site",
        geom = point(lon = 30.0, lat = 30.0)
      )
    ) ++ Vector(
      record(id = "zx_fort", label = "Zxfort", kind = "site", geom = point(lon = 33.0, lat = 36.0)),
      record(
        id = "zx_ville",
        label = "Zxville",
        kind = "region",
        geom = """{"type":"Polygon","coordinates":[[[40,40],[42,40],[42,42],[40,42],[40,40]]]}"""
      )
    )

  private def collection: Vector[FindingCheckServiceContract.Seed] = Vector(
    FindingCheckServiceContract.Seed("zxs2019_places#0", Some("Zxville"), Some((30.0, 30.0))),
    FindingCheckServiceContract.Seed("zxs2019_places#1", Some("Zxfort"), None),
    FindingCheckServiceContract.Seed("zxs2019_places#2", Some("Zxnowhere"), Some((22.5, 37.5))),
    FindingCheckServiceContract.Seed("zxs2019_places#3", Some("Zxfort"), Some((33.0, 36.0)))
  )

  private def seeded[A](use: FindingCheckService => A): A =
    withServices(collection) { (gazetteer, checks) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
      val imported = gazetteer.importText(None, GazetteerService.Dataset.Seed, places)
      assert(imported.isRight, imported.toString)
      use(checks)
    }

  test("finding-geocode lists the point the old geocoder chose, the fix moves it, and it is listed no more"):
    seeded { checks =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      assertEquals(
        checks
          .moves()
          .map(_.map(move => (FindingCheck.Citekey.rawOf(move.located.citekey), Place.Id.rawOf(move.to.placeId)))),
        Right(Vector("zxs2019_places" -> "zx_ville"))
      )
      assertEquals(checks.regeocode().map(FindingCheck.Count.rawOf), Right(1))
      assertEquals(checks.moves().map(_.size), Right(0))
      assertEquals(checks.regeocode().map(FindingCheck.Count.rawOf), Right(0))
    }

  test("finding-unplaced lists a named finding with no point, the fix places it, a placed one is never listed"):
    seeded { checks =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      assertEquals(
        checks
          .placements()
          .map(_.map(found => (FindingPlaces.Finding.Id.rawOf(found.named.finding), Place.Id.rawOf(found.to.placeId)))),
        Right(Vector("zxs2019_places#1" -> "zx_fort"))
      )
      assertEquals(checks.place().map(FindingCheck.Count.rawOf), Right(1))
      assertEquals(checks.placements().map(_.size), Right(0))
    }

  test("finding-placeholder lists a grid-centre point whose name resolves to nothing, and has no fix"):
    seeded { checks =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(
        checks.placeholders().map(_.map(found => FindingPlaces.Finding.Id.rawOf(found.finding))),
        Right(Vector("zxs2019_places#2"))
      )
    }

  test("an empty collection reports nothing and fixes nothing"):
    withServices(Vector.empty) { (_, checks) =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      assertEquals(checks.moves().map(_.size), Right(0))
      assertEquals(checks.placements().map(_.size), Right(0))
      assertEquals(checks.placeholders().map(_.size), Right(0))
      assertEquals(checks.regeocode().map(FindingCheck.Count.rawOf), Right(0))
      assertEquals(checks.place().map(FindingCheck.Count.rawOf), Right(0))
    }

object FindingCheckServiceContract:
  final case class Seed(id: String, name: Option[String], at: Option[(Double, Double)]):
    def period: Place.Period = Place.Period(start = Some(Year(-1500L)), end = Some(Year(-1400L)))
