package com.histmersion
package server

import domain.catalogue.events.GeometryCodec
import domain.catalogue.gazetteer.{GazetteerService, PostgresGazetteerRepository}
import domain.catalogue.places.{CatalogueState, FindingPlaces, Place}
import domain.kernel.creator.Creator
import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.{Period, Year}
import domain.library.{Citekey, LibraryState}
import domain.library.findings.Finding
import domain.library.sources.{Deletion, Patch, PostgresSourceRepository, Put, Samples, Source, SourceService}
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.text.Show.shown
import util.database.{Instance, SharedMemory, TestDatabase}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class SourcePlacementSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  private val key = Citekey("zz_findings")
  private val place = Place(
    Place.Id("zz_site"),
    Place.Label("Zz site"),
    Place.Kind("site"),
    Some(Place.Geometry("""{"type":"Point","coordinates":[34.6,40]}""")),
    Place.Period(start = Some(Year(-1600L)), end = Some(Year(-1100L)))
  )
  private val tolerance = GazetteerService.ToleranceKm(10.0)
  private val creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  private given DummyImplicit => Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)

  private def withService(twin: Twin)(use: (SourceService, () => Set[(String, String)], () => Unit) => Unit): Unit =
    twin match
      case Twin.Memory =>
        val memory = SharedMemory()
        val library = memory.cell(LibraryState.empty)
        val catalogue = memory.cell(CatalogueState(places = Map(place.id -> place)))
        val sources = SourceService.InMemory(
          library,
          Samples.site,
          placement = Some(FindingPlaces.InMemory(catalogue, GeometryCodec(), tolerance))
        )
        use(
          sources,
          () => catalogue.get().placements.map((id, place) => id -> place.shown),
          () => {
            val _ = catalogue.updateAndGet(_.modify(_.placements).setTo(Set.empty))
          }
        )
      case Twin.Postgres =>
        TestDatabase.scratch("source_placement") { settings =>
          TestDatabase.opened(settings, Instance.Holder("source-placement")) { database =>
            val _ = database.migrate().fold(problems => fail(problems.toString), identity)
            val _ = database.transactor
              .write {
                Right(sql"""INSERT INTO places (id, label, kind, geom, period, creator)
                    VALUES (${place.id}, ${place.label}, ${place.kind},
                      ST_SetSRID(ST_GeomFromGeoJSON(${place.geometry}), 4326),
                      int8range(-1600, -1100, '[]'), ${StoredCreator.column(creator)})""".update.written)
              }
              .fold(problems => fail(problems.toString), identity)
            val sources = SourceService(
              database.transactor,
              PostgresSourceRepository(Some(PostgresGazetteerRepository() -> tolerance)),
              Samples.site,
              Source.Referrer.Registry.none
            )
            use(
              sources,
              () =>
                database.transactor
                  .read {
                    sql"SELECT finding_id, place_id FROM finding_places".query[(String, String)].rows.map(_.toSet)
                  }
                  .fold(problems => fail(problems.toString), identity),
              () => {
                val _ = database.transactor
                  .write(Right(sql"DELETE FROM finding_places".update.written))
                  .fold(problems => fail(problems.toString), identity)
              }
            )
          }
        }

  private def finding: Finding.Input = Finding.Input(
    claim = Finding.Claim("The walls stood."),
    region = None,
    point = Some(LatLon(Latitude(40.0), Longitude(34.6))),
    period = Period.from(Year(-1300L), Year(-1200L)).toOption,
    periodName = None,
    tags = Vector.empty,
    confidence = None,
    significance = None
  )

  private def put: Put = Put(
    title = Source.Title("The walls"),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = None,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = None,
    notes = None,
    citedBy = None,
    influential = None,
    provenance = None,
    calibre = None,
    findings = Vector(finding),
    edges = Vector.empty
  )

  Twin.values.foreach { twin =>
    test(s"${twin.label} places put and patch findings immediately and removes obsolete locations"):
      withService(twin) { (sources, locations, clear) =>
        val first = sources.put(key, put, creator).fold(problems => fail(problems.toString), identity)
        val placed = Set("zz_findings#0" -> "zz_site")
        assertEquals(locations(), placed)
        clear()
        assertEquals(locations(), Set.empty[(String, String)])
        assert(sources.patch(key, Patch.empty, creator).isRight)
        assertEquals(locations(), placed)
        assert(sources.put(key, put, creator).isRight)
        assertEquals(locations(), placed)
        val moved = finding.modify(_.point).setTo(Some(LatLon(Latitude(50.0), Longitude(34.6))))
        val patch =
          Patch.empty.modify(_.findings).setTo(Some(Patch.Findings(Vector.empty, Vector.empty, Some(Vector(moved)))))
        assert(sources.patch(key, patch, creator).isRight)
        assertEquals(locations(), Set.empty[(String, String)])
        assert(
          sources
            .patch(
              key,
              patch.modify(_.findings).setTo(Some(Patch.Findings(Vector.empty, Vector.empty, Some(Vector(finding))))),
              creator
            )
            .isRight
        )
        assertEquals(locations(), placed)
        val stale = patch.modify(_.expected).setTo(Some(Samples.tell.updated))
        assert(sources.patch(key, stale, creator).isLeft)
        assertEquals(locations(), placed)
        assertEquals(sources.get(key).map(_.uid), Right(first.uid))
        assert(sources.put(key, put.modify(_.findings).setTo(Vector.empty), creator).isRight)
        assertEquals(locations(), Set.empty[(String, String)])
        assert(sources.put(key, put, creator).isRight)
        assert(sources.rename(citekey = key, to = Citekey("zz_renamed"), creator = creator).isRight)
        assertEquals(locations(), Set("zz_renamed#0" -> "zz_site"))
        assert(sources.delete(Citekey("zz_renamed"), Deletion.Mode.DryRun, creator).isRight)
        assertEquals(locations(), Set("zz_renamed#0" -> "zz_site"))
        assert(sources.delete(Citekey("zz_renamed"), Deletion.Mode.Apply, creator).isRight)
        assertEquals(locations(), Set.empty[(String, String)])
      }
  }
