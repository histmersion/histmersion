package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.events.{EventService, PostgresEventRepository}
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.written
import util.runtime.Live

import java.util.concurrent.atomic.AtomicReference

final class PostgresEventLinkServiceSuite extends EventLinkServiceContract:
  private def application: Instance.Holder = Instance.Holder("event-link-service-suite")

  private def passageSource: Passage.Source = TestPassageSource.postgres

  private def service(
      database: Database,
      attester: EventLinkService.Attester,
      settings: Live[EventLinkService.Settings] = Live.fixed(EvidenceSamples.linkSettings)
  ): EventLinkService =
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
      settings = settings,
      attester = attester
    )

  protected def withSeeded[A](use: EventLinkService => A): A =
    TestDatabase.scratch("catalogue_event_links") { db =>
      TestDatabase.opened(db, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val inserted = database.transactor.write(Right(EvidenceSamples.seed.map(_.update.written).sum))
        assertEquals(inserted, Right(14))
        use(service(database, EventLinkService.Attester.none))
      }
    }

  protected def withAttesting[A](use: EventLinkService => A): A =
    TestDatabase.scratch("catalogue_event_links_attesting") { db =>
      TestDatabase.opened(db, application) { database =>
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

  protected def withLiveSettings[A](
      use: (EventLinkService, AtomicReference[EventLinkService.Settings]) => A
  ): A =
    TestDatabase.scratch("catalogue_event_links_live") { db =>
      TestDatabase.opened(db, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val inserted = database.transactor.write(Right(EvidenceSamples.seed.map(_.update.written).sum))
        assertEquals(inserted, Right(14))
        val settings = new AtomicReference(EvidenceSamples.linkSettings)
        val live = new Live[EventLinkService.Settings]:
          def current: EventLinkService.Settings = settings.get()
        use(service(database, EventLinkService.Attester.none, live), settings)
      }
    }
