package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.events.{Event, EventService, PostgresEventRepository}
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresEventLinkServiceSuite extends EventLinkServiceContract:
  private def application: Instance.Holder = Instance.Holder("event-link-service-suite")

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

  private def service(database: Database, attester: EventLinkService.Attester): EventLinkService =
    EventLinkService(
      transactor = database.transactor,
      repository = PostgresEventLinkRepository(
        PostgresEventRepository(
          catalogues = Vector.empty,
          linksKm = EventService.Tolerance.Km.lifted(150.0),
          linksYears = EventService.Tolerance.Years.lifted(100L),
          nearFindingsLimit = EventService.Limit.lifted(3),
          leadsKm = EventService.Tolerance.Km.lifted(300.0),
          leadsYears = EventService.Tolerance.Years.lifted(100L)
        )
      ),
      sources = passageSource,
      weights = EvidenceSamples.weights,
      attester = attester
    )

  protected def withSeeded[A](use: EventLinkService => A): A =
    TestDatabase.scratch("catalogue_event_links") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val inserted = database.transactor.write(Right(EvidenceSamples.seed.map(_.update.written).sum))
        assertEquals(inserted, Right(14))
        use(service(database, EventLinkService.Attester.none))
      }
    }

  protected def withAttesting[A](use: EventLinkService => A): A =
    TestDatabase.scratch("catalogue_event_links_attesting") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val inserted = database.transactor.write(Right(EvidenceSamples.seed.map(_.update.written).sum))
        assertEquals(inserted, Right(14))
        val attester = EventLinkService.Attester.of(
          AttestationService(
            transactor = database.transactor,
            repository = PostgresAttestationRepository(),
            sources = passageSource
          )
        )
        use(service(database, attester))
      }
    }
