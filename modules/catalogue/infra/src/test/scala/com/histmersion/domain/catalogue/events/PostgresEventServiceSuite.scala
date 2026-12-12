package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresEventServiceSuite extends EventServiceContract:
  private def application: Instance.Holder = Instance.Holder("event-service-suite")

  private def service(
      database: Database,
      sources: Event.Query.SourceFilter = EventServiceContract.sourceFilter
  ): EventService =
    EventService(
      transactor = database.transactor,
      repository = PostgresEventRepository(
        catalogues = catalogues,
        linksKm = EventService.Tolerance.Km.lifted(150.0),
        linksYears = EventService.Tolerance.Years.lifted(100L),
        nearFindingsLimit = proximity.findingsLimit,
        leadsKm = EventService.Tolerance.Km.lifted(300.0),
        leadsYears = EventService.Tolerance.Years.lifted(100L)
      ),
      sources = sources,
      catalogues = catalogues,
      geometry = GeometryCodec()
    )

  test("list, map and leads propagate source-filter failures"):
    val problems: Problems = NonEmptyVector.one(Event.Problem.Missing(Event.Id("source-filter-refused")))
    val refused = new Event.Query.SourceFilter:
      def sourceKeys(filter: Event.Query.Filter, scope: Place.Scope)(using
          ReadTx
      ): Either[Problems, Option[Vector[Event.Citekey]]] = Left(problems)
    TestDatabase.scratch("catalogue_events_filter_failure") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val events = service(database, refused)
        given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
        assertEquals(events.list(Event.Query()).map(_ => ()), Left(problems))
        assertEquals(
          events.geo(Event.Query(), Event.Geo.Limit(10), EventService.GeoTolerance(0.01)).map(_ => ()),
          Left(problems)
        )
        assertEquals(
          events
            .leads(
              Event.Query(),
              EventService.Tolerance.Km(300.0),
              EventService.Tolerance.Years(100L),
              EventService.Limit(10),
              EventService.Offset(0)
            )
            .map(_ => ()),
          Left(problems)
        )
      }
    }

  protected def withService[A](use: EventService => A): A =
    TestDatabase.scratch("catalogue_events") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(service(database))
      }
    }

  protected def withSeeded[A](use: EventService => A): A =
    TestDatabase.scratch("catalogue_events_seeded") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database.transactor)
        use(service(database))
      }
    }

  protected def withLiteral[A](use: EventService => A): A =
    TestDatabase.scratch("catalogue_events_literal") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        seed(database.transactor)
        assertEquals(
          database.transactor.write(
            Right(
              sql"UPDATE events SET label = ${literal.label}, central = ${literal.central}, plus_minus = ${literal.plusMinus} WHERE id = ${literal.id}".update.written
            )
          ),
          Right(1)
        )
        use(service(database))
      }
    }

  protected def withUndated[A](use: EventService => A): A =
    TestDatabase.scratch("catalogue_events_undated") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database.transactor)
        val creator = """{"kind": "manual", "surface": "rest"}"""
        val inserted = database.transactor.write(
          Right(
            sql"""INSERT INTO events (id, label, kind, historicity, scale, creator)
                VALUES ('zz_undated', 'Undated event', 'war', 'attested', 'regional', $creator::jsonb)""".update.written
          )
        )
        assertEquals(inserted, Right(1))
        use(service(database))
      }
    }

  protected def withRelations[A](use: EventService => A): A =
    TestDatabase.scratch("catalogue_events_relations") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database.transactor)
        val inserted = database.transactor.write(
          Right(
            Vector(
              sql"""INSERT INTO sources (citekey, title, creator) VALUES ('zzorder2026', 'Ordering source', '{"kind":"unattributed","surface":"rest"}')""".update.written,
              sql"""INSERT INTO attestations (id, citekey, target_type, target_id, quote, creator) OVERRIDING SYSTEM VALUE VALUES
                (30, 'zzvolc2004_ash', 'event', 'gvp_13879', 'Later quote', '{"kind":"unattributed","surface":"rest"}'),
                (20, 'zzvolc2004_ash', 'event', 'gvp_13879', 'First quote', '{"kind":"unattributed","surface":"rest"}'),
                (40, 'zzhill1990_battle', 'event', 'gvp_13879', 'Other source', '{"kind":"unattributed","surface":"rest"}'),
                (50, 'zzhill1990_battle', 'event', 'zz_battle', 'Primary quote', '{"kind":"unattributed","surface":"rest"}')""".update.written,
              sql"INSERT INTO event_datings (event_id, citekey) VALUES ('gvp_13879', 'zzhill1990_battle')".update.written,
              sql"""INSERT INTO event_edges (src_id, dst_id, kind, citekey) VALUES
            ('zz_war', 'zz_battle', 'related', 'zzvolc2004_ash'),
            ('zz_battle', 'zz_war', 'caused', 'zzvolc2004_ash'),
            ('zz_fire', 'zz_battle', 'caused', 'zzvolc2004_ash'),
            ('zz_battle', 'zz_war', 'associated', 'zzvolc2004_ash')""".update.written,
              sql"""INSERT INTO event_participants (event_id, actor, role) VALUES
            ('zz_battle', 'A defenders', 'defender'), ('zz_battle', 'Z attackers', 'attacker')""".update.written,
              sql"""INSERT INTO corrections (id, target_kind, target_id, field, value, upstream_value, status, creator) VALUES
              (5, 'event', 'gvp_13879', 'kind', '"eruption"', 'null', 'conflict', '{"kind":"unattributed","surface":"rest"}'),
              (4, 'event', 'gvp_13879', 'citekey', '"zzorder2026"', 'null', 'active', '{"kind":"unattributed","surface":"rest"}')""".update.written,
              sql"""INSERT INTO event_link_candidates (event_id, citekey, score, status, creator) VALUES
            ('gvp_13879', 'zzhill1990_battle', 0.4, 'proposed', '{"kind":"unattributed","surface":"rest"}'),
            ('gvp_13879', 'zzorder2026', 0.9, 'proposed', '{"kind":"unattributed","surface":"rest"}')""".update.written,
              sql"""INSERT INTO event_catalogue (provider, provider_id, event_id, label, kind, record) VALUES
            ('aaa', '2', 'gvp_13879', 'Second record', 'eruption', '{}'),
            ('aaa', '1', 'gvp_13879', 'First record', 'eruption', '{}')""".update.written
            ).sum
          )
        )
        assertEquals(inserted, Right(18))
        resetCorrectionSequence(database.transactor)
        use(service(database))
      }
    }

  protected def withFindings[A](use: EventService => A): A =
    TestDatabase.scratch("catalogue_events_findings") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database.transactor)
        locatedFindings.foreach { finding =>
          val id = Event.FindingRef.Id.rawOf(finding.id)
          val citekey = Event.Citekey.rawOf(finding.citekey)
          val claim = Event.FindingRef.Claim.rawOf(finding.claim)
          val lat = finding.point.map(point => Place.Lat.rawOf(point.lat))
          val lon = finding.point.map(point => Place.Lon.rawOf(point.lon))
          val first = finding.period.start.map(_.rawValue)
          val last = finding.period.end.map(_.rawValue)
          val inserted = database.transactor.write(
            Right(
              sql"""INSERT INTO findings (id, citekey, claim, geom, period, creator)
              VALUES ($id, $citekey, $claim, ST_SetSRID(ST_Point($lon, $lat), 4326),
                      int8range($first, $last, '[]'), '{"kind":"unattributed","surface":"rest"}')""".update.written
            )
          )
          assertEquals(inserted, Right(1))
        }
        use(service(database))
      }
    }

  protected def withOutlines[A](use: EventService => A): A =
    TestDatabase.scratch("catalogue_events_outlines") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database.transactor)
        val inserted = database.transactor.write(
          Right(
            Vector(
              sql"""INSERT INTO places (id, label, kind, geom, creator)
            VALUES ('zz_area', 'Outline region', 'region',
              ST_GeomFromGeoJSON('{"type":"Polygon","coordinates":[[[10,10],[20,10],[20,20],[10,20],[10,10]]]}'),
              '{"kind":"unattributed","surface":"rest"}')""".update.written,
              sql"""UPDATE places SET geom_clipped = ST_GeomFromGeoJSON('{"type":"Polygon","coordinates":[[[10,10],[11,10.001],[12,10],[12,12],[10,12],[10,10]]]}') WHERE id = 'zz_area'""".update.written,
              sql"""INSERT INTO events (id, label, kind, not_before, not_after, historicity, scale, place_id, creator)
            VALUES ('zz_region', 'Clipped region', 'war', -1320, -1280, 'attested', 'regional', 'zz_area',
              '{"kind":"unattributed","surface":"rest"}')""".update.written,
              sql"UPDATE events SET place_id = 'zz_area' WHERE id = 'zz_war'".update.written
            ).sum
          )
        )
        assertEquals(inserted, Right(4))
        use(service(database))
      }
    }

  private def resetCorrectionSequence(transactor: Transactor): Unit =
    val _ = transactor.write(
      Right(
        sql"SELECT setval('public.corrections_id_seq', COALESCE((SELECT MAX(id) FROM corrections), 1), true)"
          .query[Long]
          .rows
      )
    )

  private def seed(transactor: Transactor): Unit =
    val creator = """{"kind": "manual", "surface": "rest"}"""
    val _ = transactor.write(
      Right(
        Vector(
          sql"""INSERT INTO places (id, label, kind, geom, dataset, creator)
                VALUES ('zz_hill', 'Zzhill', 'site', ST_SetSRID(ST_GeomFromGeoJSON('{"type":"Point","coordinates":[34.5,40.1]}'), 4326), 'local', $creator::jsonb)""".update.written,
          sql"""INSERT INTO sources (citekey, title, year, tags, creator)
                VALUES ('zzhill1990_battle', 'Battle of Zzhill, 1290 BCE', 1990, '{oracle}', $creator::jsonb),
                       ('zzvolc2004_ash', 'Ash over Zzport', 2004, '{oracle}', $creator::jsonb)""".update.written,
          sql"""INSERT INTO events (id, label, kind, not_before, not_after, historicity, geom, place_id, parent_id, description, citekey, scale, creator)
                VALUES ('zz_battle', 'Battle of Zzhill', 'battle', -1310, -1290, 'attested', NULL, 'zz_hill', NULL, 'fought below the walls', 'zzhill1990_battle', NULL, $creator::jsonb),
                       ('zz_fire', 'Zzhill burns', 'destruction', -1290, -1270, 'attested', NULL, 'zz_hill', 'zz_battle', NULL, NULL, NULL, $creator::jsonb),
                       ('zz_war', 'The Zzmarch war', 'war', -1320, -1280, 'attested', ST_SetSRID(ST_GeomFromGeoJSON('{"type":"Polygon","coordinates":[[[30,36],[40,36],[40,42],[30,42],[30,36]]]}'), 4326), NULL, NULL, 'a war of the march lords', NULL, 'regional', $creator::jsonb),
                       ('gvp_13879', 'An eruption, named by a person', 'eruption', -1624, -1596, 'attested', NULL, NULL, NULL, 'edited', NULL, NULL, $creator::jsonb)""".update.written,
          sql"""UPDATE events SET central = -1610, plus_minus = 14, dating_method = 'Isotopic: 14C (calibrated)', names = '{Eruption of Santorini}', catalogue = 'gvp', geom = ST_SetSRID(ST_Point(25.4, 36.4), 4326) WHERE id = 'gvp_13879'""".update.written,
          sql"INSERT INTO event_aliases (alias, event_id) VALUES ('zz_ash', 'gvp_13879')".update.written,
          sql"""INSERT INTO attestations (citekey, target_type, target_id, creator)
                VALUES ('zzvolc2004_ash', 'event', 'zz_fire', $creator::jsonb)""".update.written,
          sql"""INSERT INTO event_datings (event_id, citekey, not_before, not_after, method, note)
                VALUES ('gvp_13879', 'zzvolc2004_ash', -1624, -1596, '14C', 'calibrated')""".update.written,
          sql"""INSERT INTO event_edges (src_id, dst_id, kind, citekey, note)
                VALUES ('zz_battle', 'zz_fire', 'caused', 'zzhill1990_battle', NULL)""".update.written,
          sql"""INSERT INTO event_participants (event_id, actor, role, citekey)
                VALUES ('zz_battle', 'Zzhill defenders', 'defender', 'zzhill1990_battle')""".update.written,
          sql"""INSERT INTO corrections (id, target_kind, target_id, field, value, upstream, upstream_value, status, creator) VALUES
                (1, 'event', 'gvp_13879', 'description', '"edited"', 'gvp', '"original"', 'active', $creator::jsonb),
                (2, 'event', 'gvp_13879', 'label', '"agreed label"', 'gvp', '"original"', 'agreed', $creator::jsonb),
                (3, 'event', 'gvp_13879', 'central', '"conflicting"', 'gvp', '"original"', 'conflict', $creator::jsonb)""".update.written,
          sql"""INSERT INTO event_link_candidates (event_id, citekey, score, status, findings, passages, reasons, creator) VALUES
                ('gvp_13879', 'zzvolc2004_ash', 0.4, 'proposed', '{zzvolc2004_ash#0}', '[{"name":"Eruption","quote":"eruption","start":7,"end":15,"context":"Sample eruption nearby."}]', '{near}', $creator::jsonb),
                ('zz_battle', 'zzhill1990_battle', 0.9, 'confirmed', '{}', '[]', '{}', $creator::jsonb)""".update.written,
          sql"""INSERT INTO event_catalogue (provider, provider_id, event_id, url, label, kind, vei, record)
                VALUES ('gvp', '13879', 'gvp_13879', 'gvp-url', 'Eruption of Santorini', 'eruption', 7, '{"provider":"gvp","providerId":"13879","label":"Eruption of Santorini","kind":"eruption","timeSpan":{"notBefore":-1624,"beginBy":null,"endFrom":null,"notAfter":-1596},"central":-1610,"plusMinus":14,"datingMethod":"Isotopic: 14C (calibrated)","historicity":"attested","description":"Confirmed Eruption at Santorini; VEI 7"}')""".update.written
        ).sum
      )
    )
    resetCorrectionSequence(transactor)
