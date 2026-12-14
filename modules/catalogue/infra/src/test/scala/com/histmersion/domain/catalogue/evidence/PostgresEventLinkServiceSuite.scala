package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.EventReadService
import domain.catalogue.events.{Event, EventService, PostgresEventRepository}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}
import util.runtime.Live

import com.augustnagro.magnum.sql

import java.util.concurrent.atomic.AtomicReference

final class PostgresEventLinkServiceSuite extends EventLinkServiceContract:
  private def application: Instance.Holder = Instance.Holder("event-link-service-suite")

  private def service(
      database: Database,
      settings: Live[EventLinkService.Settings] = Live.fixed(EvidenceSamples.linkSettings),
      filter: Event.Query.SourceFilter = Event.Query.SourceFilter.none
  ): EventLinkService =
    EventLinkService(
      transactor = database.transactor,
      repository = PostgresEventLinkRepository(
        EventReadService(
          database.transactor,
          PostgresEventRepository(
            catalogues = Vector.empty,
            linksKm = EventService.Tolerance.Km.lifted(150.0),
            linksYears = EventService.Tolerance.Years.lifted(100L),
            nearFindingsLimit = EventService.Limit.lifted(3),
            leadsKm = EventService.Tolerance.Km.lifted(300.0),
            leadsYears = EventService.Tolerance.Years.lifted(100L)
          )
        )
      ),
      sources = TestPassageSource.postgres,
      settings = settings,
      attestations = PostgresAttestationRepository(),
      filter = filter
    )

  private def seeded[A](name: String)(use: Database => A): A =
    TestDatabase.scratch(name) { db =>
      TestDatabase.opened(db, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val inserted = database.transactor.write(Right(EvidenceSamples.seed.map(_.update.written).sum))
        assertEquals(inserted, Right(14))
        use(database)
      }
    }

  protected def withSeeded[A](use: EventLinkService => A): A =
    seeded("catalogue_event_links")(database => use(service(database)))

  protected def withAttesting[A](use: EventLinkService => A): A =
    seeded("catalogue_event_links_attesting")(database => use(service(database)))

  protected def withFiltered[A](use: EventLinkService => A): A =
    seeded("catalogue_event_links_filtered")(database => use(service(database, filter = EvidenceSamples.sourceFilter)))

  protected def withLiveSettings[A](
      use: (EventLinkService, AtomicReference[EventLinkService.Settings]) => A
  ): A =
    seeded("catalogue_event_links_live") { database =>
      val settings = new AtomicReference(EvidenceSamples.linkSettings)
      val live = new Live[EventLinkService.Settings]:
        def current: EventLinkService.Settings = settings.get()
      use(service(database, live), settings)
    }

  test("a confirm that fails after attesting another source writes nothing"):
    seeded("catalogue_event_links_atomic") { database =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val added = database.transactor.write(
        Right(
          sql"""INSERT INTO sources (citekey, title, creator)
                VALUES ('zzbroken', 'Unreadable', ${EvidenceSamples.creatorJson}::jsonb)""".update.written
        )
      )
      assertEquals(added, Right(1))
      val links = service(database)
      val failed = links.apply(
        EvidenceSamples.zzWar.id,
        EventLinkService.Apply(
          recompute = EventLinkService.Recompute.Reuse,
          confirm = Vector(Event.Citekey("zzhill1990_battle"), TestPassageSource.broken),
          reject = Vector.empty
        )
      )
      assert(failed.isLeft, failed.toString)
      val written = database.transactor.read(
        sql"""SELECT (SELECT count(*)::int FROM attestations WHERE target_id = 'zz_war'),
                     (SELECT count(*)::int FROM event_link_candidates WHERE event_id = 'zz_war')"""
          .query[(Int, Int)]
          .rows
      )
      assertEquals(written, Right(Vector((0, 0))))
    }
