package com.histmersion
package domain.catalogue.events

import domain.catalogue.events.EventReadService
import domain.catalogue.evidence.{
  EventLinkService,
  EvidenceSamples,
  PostgresAttestationRepository,
  PostgresEventLinkRepository,
  TestPassageSource
}
import domain.catalogue.stored.CatalogueRecordJson
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.written
import util.runtime.Live

import com.augustnagro.magnum.sql

final class PostgresEventImportServiceSuite extends EventImportServiceContract:
  private def application: Instance.Holder = Instance.Holder("event-import-service-suite")

  private def env(database: Database): Env =
    val repository = PostgresEventRepository(
      catalogues = catalogues,
      linksKm = EventService.Tolerance.Km.lifted(150.0),
      linksYears = EventService.Tolerance.Years.lifted(100L),
      nearFindingsLimit = EventService.Limit.lifted(3),
      leadsKm = EventService.Tolerance.Km.lifted(300.0),
      leadsYears = EventService.Tolerance.Years.lifted(100L)
    )
    Env(
      store = EventImportService(
        transactor = database.transactor,
        repository = PostgresEventImportRepository(repository),
        geometry = GeometryCodec(),
        clock = clock
      ),
      events = EventService(
        transactor = database.transactor,
        repository = repository,
        sources = Event.Query.SourceFilter.none,
        catalogues = catalogues,
        geometry = GeometryCodec(),
        clock = clock
      ),
      links = EventLinkService(
        transactor = database.transactor,
        repository = PostgresEventLinkRepository(EventReadService(database.transactor, repository)),
        sources = TestPassageSource.postgres,
        settings = Live.fixed(EvidenceSamples.linkSettings),
        attestations = PostgresAttestationRepository(),
        filter = Event.Query.SourceFilter.none
      )
    )

  private def withDatabase[A](use: (Database, Env) => A): A =
    TestDatabase.scratch("catalogue_event_imports") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(database, env(database))
      }
    }

  protected def withEnv[A](use: Env => A): A = withDatabase((_, environment) => use(environment))

  test("a stored record that no longer decodes is counted and left alone"):
    withDatabase { (database, environment) =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val _ = finished(jobs(environment, Scripted(gvpParts())).run(request(gvpCatalogue), free))
      val broken = database.transactor.write(
        Right(
          sql"""UPDATE event_catalogue SET record = '{"provider":"gvp"}'::jsonb WHERE provider_id = '13882'""".update.written
        )
      )
      assertEquals(broken, Right(1))
      val records = environment.store.records(Some(gvpCatalogue)).getOrElse(fail("records"))
      assertEquals((records.rows.size, EventImportService.Count.rawOf(records.undecodable)), (2, 1))
      val rederived = jobs(environment, Scripted(gvpParts()))
        .rederive(EventJobs.RederiveRequest(Some(gvpCatalogue), EventJobs.DryRun.DryRun), free)
        .getOrElse(fail("rederive"))
      assertEquals(EventImportService.Count.rawOf(rederived.undecodable), 1)
    }

  test("the stored record keeps master's JSON shape"):
    withEnv { environment =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val _ = finished(jobs(environment, Scripted(gvpParts())).run(request(gvpCatalogue), free))
      val records = environment.store.records(Some(gvpCatalogue)).getOrElse(fail("records"))
      assertEquals(records.rows.map(_.record), Vector(minoanEruption, hieraEruption, thiaEruption))
      assertEquals(CatalogueRecordJson.read(CatalogueRecordJson.written(minoan)), Some(minoan))
    }
