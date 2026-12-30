package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.events.GeometryCodec
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{CatalogueState, FindingPlaces, Place, PlaceService}
import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.time.Year
import util.data.exchange.Bundle
import util.database.SharedState

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.LocalDate

final class CatalogueAuxiliarySuite extends FunSuite:
  private def day(number: Int): Bundle.Time = Bundle.Time.startOf(LocalDate.of(2030, 1, number))

  private val gazetteer = Place.Id("zz_gazetteer")
  private val held =
    Place(gazetteer, Place.Label("Gazetteer place"), Place.Kind("settlement"), dataset = Some(Place.Dataset("seed")))

  private def fortified(updated: Int): CatalogueAuxiliary.Overridden =
    CatalogueAuxiliary.Overridden(
      Place.Override(
        placeId = gazetteer,
        kind = Some(Place.Kind("fortress")),
        period = Some(Place.Period(start = Some(Year(-1500L)), end = Some(Year(-1200L)))),
        reason = Some(Place.Override.Reason("dated by its excavation")),
        sourceKind = Place.Kind("settlement"),
        sourcePeriod = Place.Period(start = None, end = None),
        sourceStartUnknown = Place.Override.SourceStartUnknown(literal = false),
        point = None,
        sourceGeom = None
      ),
      Creator.unrecorded,
      createdAt = day(1),
      updatedAt = day(updated)
    )

  private val codec = GeometryCodec()
  private val tolerance = GazetteerService.ToleranceKm(10.0)

  private def auxiliary(): CatalogueAuxiliary.InMemory =
    CatalogueAuxiliary.InMemory(SharedState(CatalogueState(places = Map(held.id -> held))), codec, tolerance)

  test("an imported override re-places the findings of that place, and only of that place"):
    given WriteTx = new WriteTx {}
    val point = Place.Point(Place.Lat(39.25), Place.Lon(35.5))
    val site = held
      .modify(_.kind)
      .setTo(Place.Kind("site"))
      .modify(_.geometry)
      .setTo(Some(PlaceService.pointGeometry(point)))
      .modify(_.period)
      .setTo(Place.Period(start = Some(Year(-2000L)), end = Some(Year(-1900L))))
    val other = Place.Id("zz_other")
    val dated = Place.Period(start = Some(Year(-1400L)), end = Some(Year(-1300L)))
    val finding = FindingPlaces.Finding(FindingPlaces.Finding.Id("zz_walls#0"), None, Some(dated), Some(point))
    val state = SharedState(
      CatalogueState(
        places = Map(site.id -> site, other -> held.modify(_.id).setTo(other)),
        findings = Vector(finding),
        placements = Set("zz_elsewhere#0" -> other)
      )
    )
    val memory = CatalogueAuxiliary.InMemory(state, codec, tolerance)
    val siteOverride = fortified(3).modify(_.value.kind).setTo(None)
    assertEquals(memory.imported(CatalogueAuxiliary.Import(overrides = Vector(siteOverride))), Right(()))
    assertEquals(state.get().placements, Set("zz_walls#0" -> gazetteer, "zz_elsewhere#0" -> other))

  test("an override of a place held here is applied, and an older one changes nothing"):
    given WriteTx = new WriteTx {}
    val memory = auxiliary()
    assertEquals(memory.imported(CatalogueAuxiliary.Import(overrides = Vector(fortified(3)))), Right(()))
    assertEquals(memory.overrides(Bundle.Scope(None)).map(_.map(_.updatedAt)), Right(Vector(day(3))))
    assertEquals(memory.imported(CatalogueAuxiliary.Import(overrides = Vector(fortified(2)))), Right(()))
    assertEquals(memory.overrides(Bundle.Scope(None)).map(_.map(_.updatedAt)), Right(Vector(day(3))))

  test("an override of a place not held here is left out"):
    given WriteTx = new WriteTx {}
    val memory = CatalogueAuxiliary.InMemory(SharedState(CatalogueState.empty), codec, tolerance)
    assertEquals(memory.imported(CatalogueAuxiliary.Import(overrides = Vector(fortified(3)))), Right(()))
    assertEquals(memory.overrides(Bundle.Scope(None)), Right(Vector.empty))

  test("a removal is recorded for a place not held here and never removes one held here"):
    given WriteTx = new WriteTx {}
    val memory = auxiliary()
    val gone = CatalogueAuxiliary.Removal(Place.Id("zz_removed"), Place.Label("Removed"), None, day(4))
    val kept = CatalogueAuxiliary.Removal(gazetteer, Place.Label("Gazetteer place"), None, day(4))
    assertEquals(memory.imported(CatalogueAuxiliary.Import(removals = Vector(gone, kept))), Right(()))
    assertEquals(memory.removals(Bundle.Scope(None)), Right(Vector(gone)))
    assertEquals(memory.removals(Bundle.Scope(Some(day(5)))), Right(Vector.empty))

  test("an old id of a gazetteer place is kept only when that place is held here"):
    given WriteTx = new WriteTx {}
    val memory = auxiliary()
    val known = CatalogueAuxiliary.GazetteerAlias(Place.Alias(Place.Alias.Alias("zz_old"), gazetteer), day(5))
    val unknown =
      CatalogueAuxiliary.GazetteerAlias(Place.Alias(Place.Alias.Alias("zz_lost"), Place.Id("zz_absent")), day(5))
    assertEquals(memory.imported(CatalogueAuxiliary.Import(gazetteerAliases = Vector(known, unknown))), Right(()))
    assertEquals(memory.gazetteerAliases(Bundle.Scope(None)), Right(Vector(known)))
