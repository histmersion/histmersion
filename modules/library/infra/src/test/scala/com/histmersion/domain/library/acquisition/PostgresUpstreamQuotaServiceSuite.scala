package com.histmersion.domain.library.acquisition

import com.histmersion.util.database.{Instance, TestDatabase}
import java.time.Clock

final class PostgresUpstreamQuotaServiceSuite extends UpstreamQuotaServiceContract:
  protected def withServices[A](clock: Clock)(use: (() => UpstreamQuotaService) => A): A =
    TestDatabase.scratch("core_quota") { settings =>
      TestDatabase.opened(settings, Instance.Holder("core-quota-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(() => UpstreamQuotaService(database.transactor, PostgresUpstreamQuotaRepository(), clock))
      }
    }
