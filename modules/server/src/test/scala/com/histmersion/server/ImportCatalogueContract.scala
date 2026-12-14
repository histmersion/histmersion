package com.histmersion
package server

import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.library.LibraryState
import domain.library.findings.Finding
import domain.library.sources.Samples
import domain.media.assets.{Asset, PictureTarget}
import domain.media.imports.ImportTarget
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant

abstract class ImportCatalogueContract extends FunSuite:
  protected def fixture[A](use: ImportCatalogue => A): A

  test("assembled import targets combine catalogue placements with the owning library facts"):
    fixture { service =>
      val query = ImportTarget.Query(
        Asset.Provider("test"),
        ImportTarget.Selection.Places,
        None,
        ImportTarget.Limit(10),
        ImportTarget.Refresh.Reuse,
        None
      )
      val snapshot = service.snapshot(query).toOption.get
      val target = PictureTarget.Place(PictureTarget.Id("zz_import_site"))
      val candidate = snapshot.candidates.find(_.target == target).get
      assertEquals(candidate.mapped, ImportTarget.Mapped.Yes)
      assertEquals(candidate.sources, ImportTarget.Count(1))
      assertEquals(candidate.findings, ImportTarget.Count(1))
      assertEquals(snapshot.context.places(target).period, ImportCatalogueContract.finding.period)
      assertEquals(snapshot.context.names(Geocode.Key.ofLabel(Place.Label("Import site"))), Set(target.key))
      assertEquals(snapshot.context.facts(target).point, None)
      assertEquals(service.snapshot(query), Right(snapshot))
    }

object ImportCatalogueContract:
  def place: Place = Place(Place.Id("zz_import_site"), Place.Label("Import site"), Place.Kind("site"))
  def finding: Finding = Finding(
    id = Finding.Id("zqalpha1990_tell#1"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:10:00Z"), Id.Random(high = 11L, low = 12L)),
    citekey = Samples.tell.citekey,
    claim = Finding.Claim("Import evidence"),
    region = None,
    point = None,
    period = Samples.lateBronze,
    periodName = None,
    tags = Vector.empty,
    confidence = None,
    significance = None,
    creator = Creator.Unknown(job = None),
    created = None,
    updated = Finding.Time.lift.carried(Samples.Moment.at("2026-12-05T09:10:00Z")),
    origin = Samples.origin
  )
  def library: LibraryState = LibraryState.empty
    .modify(_.sources)
    .setTo(Map(Samples.tell.citekey -> Samples.tell))
    .modify(_.findings)
    .setTo(Vector(finding))
  def catalogue: CatalogueState = CatalogueState(
    places = Map(place.id -> place),
    placements = Set("zqalpha1990_tell#1" -> place.id)
  )
