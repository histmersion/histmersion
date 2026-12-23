package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.{Event, GeometryCodec}
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import util.database.{SharedMemory, SharedState}
import util.identity.Record
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.UUID

final class FindingPlacesSuite extends FunSuite:
  private val id = Place.Id("zz_site")
  private val elsewhere = Place.Id("zz_elsewhere")
  private val point = Place.Point(Place.Lat(40.0), Place.Lon(34.6))
  private val codec = GeometryCodec()
  private val tolerance = GazetteerService.ToleranceKm(10.0)
  private val period = Place.Period(start = Some(Year(-1300L)), end = Some(Year(-1290L)))
  private val finding =
    FindingPlaces.Finding(FindingPlaces.Finding.Id("zz_finding"), Some(Place.Name.Value("Zz site")), Some(period), None)
  private val place = Place(
    id,
    Place.Label("Zz site"),
    Place.Kind("site"),
    Some(PlaceService.pointGeometry(point)),
    Place.Period(start = Some(Year(-1650L)), end = Some(Year(-1180L)))
  )
  private val name = Place.Name(
    id,
    Place.Name.Value("Zz site"),
    None,
    Place.Period(start = None, end = None),
    Place.Name.Manual(literal = false),
    Place.Name.ImportSource(""),
    Place.Name.ImportRef(""),
    None,
    None
  )

  private def state(facts: Vector[FindingPlaces.Finding] = Vector(finding)): CatalogueState =
    CatalogueState(
      places = Map(id -> place),
      names = Vector(name),
      findings = facts,
      placements = Set("zz_finding" -> id, "zz_finding" -> elsewhere)
    )

  test("replacing findings removes stale locations, preserves other sources and is idempotent"):
    val other = finding.modify(_.id).setTo(FindingPlaces.Finding.Id("zz_other"))
    val input = state(Vector(finding, other))
      .modify(_.placements)
      .using(_ + ("zz_other" -> id))
    val moved = finding.modify(_.point).setTo(Some(Place.Point(Place.Lat(50.0), Place.Lon(34.6))))
    val after = FindingPlaces.replace(input, Vector(finding.id), Vector(moved), codec, tolerance)
    assertEquals(after.placements, Set("zz_other" -> id))
    assertEquals(FindingPlaces.replace(after, Vector(finding.id), Vector(moved), codec, tolerance), after)
    val removed = FindingPlaces.replace(after, Vector(finding.id), Vector.empty, codec, tolerance)
    assertEquals(removed.findings, Vector(other))
    assertEquals(removed.placements, Set("zz_other" -> id))

  private def replacement: FindingPlaces.Source = FindingPlaces.Source(
    Id.of[Record](UUID(1L, 1L)),
    FindingPlaces.Source.Key("zz_source"),
    Vector(finding.modify(_.id).setTo(FindingPlaces.Finding.Id("zz_source#0")))
  )

  test("source materialization replaces only that source and preserves unrelated assignments"):
    val obsolete = finding.modify(_.id).setTo(FindingPlaces.Finding.Id("zz_source#1"))
    val before = state(Vector(finding, obsolete))
      .modify(_.placements)
      .using(_ + ("zz_source#1" -> elsewhere))
    val after = FindingPlaces.replaced(before, replacement, codec, tolerance)
    assertEquals(after.findings, Vector(finding) ++ replacement.findings)
    assertEquals(after.placements, state().placements + ("zz_source#0" -> id))
    assertEquals(FindingPlaces.replaced(after, replacement, codec, tolerance), after)
    val cleared = FindingPlaces.replaced(after, replacement.modify(_.findings).setTo(Vector.empty), codec, tolerance)
    assertEquals(cleared.findings, Vector(finding))
    assertEquals(cleared.placements, state().placements)

  test("a refused owner publication rolls back materialized findings and placements together"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val memory = SharedMemory()
    val kept = memory.cell(state())
    val service = FindingPlacements.InMemory(kept, codec, Live.fixed(tolerance))
    val refused = NonEmptyVector.one(Event.Problem.MalformedGeometry)
    assertEquals(memory.atomically(service.replaced(replacement).flatMap(_ => Left(refused))), Left(refused))
    assertEquals(kept.get(), state())
    assert(service.replaced(replacement).isRight)
    assertEquals(kept.get().placements, state().placements + ("zz_source#0" -> id))

  test("losing one location preserves another and reset restores the edited location"):
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
    val kept = SharedState(state())
    val service = PlaceService.InMemory(kept, codec, tolerance, candidates = Place.Search.Candidates(200))
    val changed = service
      .setOverride(id, Place.OverrideEdit.Put(None, Some((Some(Year(-2000L)), Some(Year(-1900L)))), None, None))
      .toOption
      .get
    assertEquals(Place.OverrideChanged.Count.rawOf(changed.findingsAfter), 0)
    assertEquals(Place.OverrideChanged.Count.rawOf(changed.unlocated), 0)
    assertEquals(kept.get().placements, Set("zz_finding" -> elsewhere))
    assert(service.setOverride(id, Place.OverrideEdit.Reset).isRight)
    assertEquals(kept.get().placements, state().placements)

  test("point overrides use the configured geodesic tolerance"):
    val facts = Vector(finding.modify(_.point).setTo(Some(point)))
    val before = state(facts)
    val far = Place.Point(Place.Lat(50.0), Place.Lon(34.6))
    val overrideRow = Place.Override(
      id,
      None,
      None,
      None,
      place.kind,
      place.period,
      Place.Override.SourceStartUnknown(literal = false),
      point = Some(PlaceService.pointGeometry(far)),
      sourceGeom = place.geometry
    )
    val after = FindingPlaces.materialise(before.modify(_.overrides).setTo(Vector(overrideRow)), id, codec, tolerance)
    assertEquals(after.placements, Set("zz_finding" -> elsewhere))
    assertEquals(FindingPlaces.materialise(before, id, codec, tolerance).placements, before.placements)

  test("imported points require exact geocodes and never match by name"):
    val before = state()
      .modify(_.places)
      .setTo(Map(id -> place.modify(_.importSource).setTo(Some(Place.ImportSource("wikidata")))))
    assertEquals(FindingPlaces.materialise(before, id, codec, tolerance).placements, Set("zz_finding" -> elsewhere))
    val located = before.modify(_.findings).setTo(Vector(finding.modify(_.point).setTo(Some(point))))
    assertEquals(FindingPlaces.materialise(located, id, codec, tolerance).placements, state().placements)

  test("polygon holes exclude interior points and their boundaries remain covered"):
    val polygon = Place.Geometry(
      """{"type":"Polygon","coordinates":[[[0,0],[4,0],[4,4],[0,4],[0,0]],[[1,1],[3,1],[3,3],[1,3],[1,1]]]}"""
    )
    def located(lat: Double, lon: Double): Boolean =
      val input =
        state(Vector(finding.modify(_.point).setTo(Some(Place.Point(Place.Lat.lifted(lat), Place.Lon.lifted(lon))))))
          .modify(_.places)
          .setTo(Map(id -> place.modify(_.kind).setTo(Place.Kind("region")).modify(_.geometry).setTo(Some(polygon))))
      FindingPlaces.materialise(input, id, codec, tolerance).placements.contains("zz_finding" -> id)
    assert(located(lat = 0.5, lon = 0.5))
    assert(!located(lat = 2.0, lon = 2.0))
    assert(located(lat = 1.0, lon = 2.0))

  test("a name's period must overlap the finding as well as the place"):
    val input = state()
      .modify(_.names)
      .setTo(Vector(name.modify(_.period).setTo(Place.Period(start = Some(Year(-2000L)), end = Some(Year(-1900L))))))
    assertEquals(FindingPlaces.materialise(input, id, codec, tolerance).placements, Set("zz_finding" -> elsewhere))
