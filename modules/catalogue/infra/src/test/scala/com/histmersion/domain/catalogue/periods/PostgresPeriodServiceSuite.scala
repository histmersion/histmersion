package com.histmersion.domain.catalogue.periods

import com.histmersion.util.database.{Instance, TestDatabase}
import java.time.{Clock, Instant, ZoneOffset}

final class PostgresPeriodServiceSuite extends PeriodServiceContract:
  private def application: Instance.Holder = Instance.Holder("period-service-suite")

  protected def withService[A](use: PeriodService => A): A =
    TestDatabase.scratch("catalogue_periods") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(
          PeriodService(
            transactor = database.transactor,
            repository = PostgresPeriodRepository(),
            site = PeriodService.Site(clock = Clock.fixed(Instant.parse("2026-12-05T10:15:30Z"), ZoneOffset.UTC))
          )
        )
      }
    }
