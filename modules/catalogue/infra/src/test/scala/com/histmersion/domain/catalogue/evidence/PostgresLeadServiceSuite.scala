package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.{Event, EventService, GeometryCodec, PostgresEventRepository}
import domain.catalogue.places.Place
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.written

final class PostgresLeadServiceSuite extends LeadServiceContract:
  private def application: Instance.Holder = Instance.Holder("lead-service-suite")

  private def sourceFilter: Event.Query.SourceFilter = new Event.Query.SourceFilter:
    def sourceKeys(filter: Event.Query.Filter, scope: Place.Scope)(using
        ReadTx
    ): Either[Problems, Option[Vector[Event.Citekey]]] = Right(None)

  private def repository: PostgresEventRepository = PostgresEventRepository(
    catalogues = Vector.empty,
    linksKm = EventService.Tolerance.Km.lifted(150.0),
    linksYears = EventService.Tolerance.Years.lifted(100L),
    nearFindingsLimit = EventService.Limit.lifted(3),
    leadsKm = EventService.Tolerance.Km.lifted(300.0),
    leadsYears = EventService.Tolerance.Years.lifted(100L)
  )

  private def services(database: Database): (EventService, LeadService) =
    val events = EventService(
      transactor = database.transactor,
      repository = repository,
      sources = sourceFilter,
      catalogues = Vector.empty,
      geometry = GeometryCodec()
    )
    (events, LeadService(database.transactor, repository, sourceFilter))

  protected def withSeeded[A](use: (EventService, LeadService) => A): A =
    TestDatabase.scratch("catalogue_leads") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val inserted = database.transactor.write(Right(EvidenceSamples.seed.map(_.update.written).sum))
        assertEquals(inserted, Right(14))
        val (events, leads) = services(database)
        use(events, leads)
      }
    }
