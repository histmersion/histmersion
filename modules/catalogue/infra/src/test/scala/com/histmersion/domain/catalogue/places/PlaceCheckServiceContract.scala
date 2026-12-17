package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year

import munit.FunSuite

abstract class PlaceCheckServiceContract extends FunSuite:
  protected def withService[A](places: Vector[PlaceCheckServiceContract.Seed])(use: PlaceCheckService => A): A

  protected def settings: PlaceCheckService.Settings =
    PlaceCheckService.Settings(
      extant = Year(2100L),
      kinds = Vector(Place.Kind("region"), Place.Kind("polity"), Place.Kind("people")),
      batch = PlaceCheckService.Batch.lifted(2),
      budget = PlaceCheckService.BudgetSeconds.lifted(20),
      tolerance = GazetteerService.ToleranceKm(10.0)
    )

  private def seed(id: String, label: String, kind: String): PlaceCheckServiceContract.Seed =
    PlaceCheckServiceContract.Seed(id = id, label = label, kind = kind, types = None, source = None)

  private def text(line: PlaceReview.Line): String = PlaceReview.Line.rawOf(line)

  test("place-kind proposes a province's region as a polity, the fix reclassifies it, and it is proposed no more"):
    withService(Vector(seed(id = "pleiades_1", label = "Zxprovince", kind = "region").typed("province"))) { checks =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      assertEquals(
        checks.proposals().map(_.map(proposal => text(proposal.detail))),
        Right(
          Vector(
            "Zxprovince: region → polity — an administrative unit (a polity); no source states its period — " +
              "add one by hand [Pleiades types: province]"
          )
        )
      )
      assertEquals(
        checks.reclassify().map(done => PointAreas.Count.rawOf(done.reclassified)),
        Right(1)
      )
      assertEquals(checks.proposals().map(_.size), Right(0))
    }

  test("place-kind merges a withdrawn duplicate into the one seed place of its name"):
    withService(
      Vector(
        seed(id = "pleiades_2", label = "Withdrawn (duplicate): Zxtown", kind = "region"),
        seed(id = "pleiades_3", label = "Zxtown", kind = "site")
      )
    ) { checks =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      assertEquals(
        checks.proposals().map(_.map(proposal => text(proposal.detail))),
        Right(
          Vector(
            "Withdrawn (duplicate): Zxtown: merge into pleiades_3 Zxtown — withdrawn by Pleiades as a duplicate of 'Zxtown'"
          )
        )
      )
      assertEquals(checks.reclassify().map(done => PointAreas.Count.rawOf(done.merged)), Right(1))
      assertEquals(checks.proposals().map(_.size), Right(0))
    }

  test("place-imported-point-area lists an imported point region by group, and the fix removes it"):
    withService(Vector(seed(id = "gn_1", label = "Zxregion", kind = "region").from("geonames"))) { checks =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val listing = checks
        .pointAreas(PointAreas.Count.lifted(10))
        .getOrElse(PointAreas.Listing(PointAreas.Count.none, Vector.empty))
      assertEquals(PointAreas.Count.rawOf(listing.count), 1)
      assertEquals(
        listing.items.map(item => (PointAreas.Text.rawOf(item.target), PointAreas.Text.rawOf(item.detail))),
        Vector(
          "geonames · region · undated" -> "1 place",
          "gn_1" -> "Zxregion (geonames region, undated)"
        )
      )
      assertEquals(checks.removePointAreas().map(removal => PointAreas.Count.rawOf(removal.removed)), Right(1))
      assertEquals(
        checks.pointAreas(PointAreas.Count.lifted(10)).map(found => PointAreas.Count.rawOf(found.count)),
        Right(0)
      )
    }

  test("a collection with nothing to review, relocate or remove reports and fixes nothing"):
    withService(Vector(seed(id = "pleiades_4", label = "Zxsite", kind = "site"))) { checks =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      assertEquals(checks.proposals().map(_.size), Right(0))
      assertEquals(checks.relocations().map(_.size), Right(0))
      assertEquals(checks.relocate().map(PointAreas.Count.rawOf), Right(0))
      assertEquals(checks.removePointAreas().map(removal => PointAreas.Count.rawOf(removal.removed)), Right(0))
    }

object PlaceCheckServiceContract:
  final case class Seed(id: String, label: String, kind: String, types: Option[String], source: Option[String]):
    def typed(featureTypes: String): Seed =
      Seed(id = id, label = label, kind = kind, types = Some(featureTypes), source = source)
    def from(importSource: String): Seed =
      Seed(id = id, label = label, kind = kind, types = types, source = Some(importSource))
    def properties: Option[String] = types.map(found => s"""{"feature_types":"$found"}""")
