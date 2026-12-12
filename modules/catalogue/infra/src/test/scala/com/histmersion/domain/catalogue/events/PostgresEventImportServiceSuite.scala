package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.evidence.{EventLinkService, EvidenceSamples, PostgresEventLinkRepository}
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.runtime.Live
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresEventImportServiceSuite extends EventImportServiceContract:
  private def application: Instance.Holder = Instance.Holder("event-import-service-suite")

  private def passageSource: Passage.Source = new Passage.Source:
    def canonical(citekey: Event.Citekey)(using ReadTx): Either[Problems, Option[Event.Citekey]] =
      sql"""SELECT s.citekey, s.citekey, 0 FROM sources s WHERE s.citekey = $citekey
            UNION ALL
            SELECT a.alias, a.citekey, 1 FROM source_aliases a WHERE a.alias = $citekey"""
        .query[(Event.Citekey, Event.Citekey, Int)]
        .rows
        .map(_.minByOption(_._3).map(_._2))
    def naming(name: Passage.Source.Name, limit: Passage.Source.Limit)(using
        ReadTx
    ): Either[Problems, Vector[Event.Citekey]] = Right(Vector.empty)
    def find(citekey: Event.Citekey, search: Passage.Source.Search)(using
        ReadTx
    ): Either[Problems, Vector[Passage]] = Right(Vector.empty)

  private def env(database: Database, reader: ScriptedReader): Env =
    val eventRepository = PostgresEventRepository(
      catalogues = catalogues,
      linksKm = EventService.Tolerance.Km.lifted(150.0),
      linksYears = EventService.Tolerance.Years.lifted(100L),
      nearFindingsLimit = EventService.Limit.lifted(3),
      leadsKm = EventService.Tolerance.Km.lifted(300.0),
      leadsYears = EventService.Tolerance.Years.lifted(100L)
    )
    val links = EventLinkService(
      transactor = database.transactor,
      repository = PostgresEventLinkRepository(eventRepository),
      sources = passageSource,
      settings = Live.fixed(EvidenceSamples.linkSettings)
    )
    Env(
      imports = EventImportService(
        transactor = database.transactor,
        repository = PostgresEventImportRepository(eventRepository),
        reader = reader.reader,
        catalogues = catalogues,
        links = links,
        sources = Event.Query.SourceFilter.none
      ),
      events = EventService(
        transactor = database.transactor,
        repository = eventRepository,
        sources = Event.Query.SourceFilter.none,
        catalogues = catalogues,
        geometry = GeometryCodec()
      ),
      links = links,
      reader = reader,
      parts = new PartsProbe:
        def partsOf(provider: String): Map[String, Int] =
          database.transactor
            .read(
              sql"SELECT part, records FROM event_import_parts WHERE provider = $provider".query[(String, Int)].rows
            )
            .map(_.toMap)
            .getOrElse(Map.empty)
    )

  protected def withServices[A](use: Env => A): A =
    TestDatabase.scratch("catalogue_event_imports") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(env(database, new ScriptedReader))
      }
    }

  protected def withFindings[A](use: Env => A): A =
    TestDatabase.scratch("catalogue_event_imports_findings") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val inserted = database.transactor.write(Right(EvidenceSamples.seed.map(_.update.written).sum))
        assertEquals(inserted, Right(14))
        use(env(database, new ScriptedReader))
      }
    }
