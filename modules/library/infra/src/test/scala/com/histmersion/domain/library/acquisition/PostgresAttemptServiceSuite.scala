package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.util.database.{Instance, TestDatabase}
import java.time.Clock

final class PostgresAttemptServiceSuite extends AttemptServiceContract:
  protected def withServices[A](clock: Clock)(
      use: (WorklistService, AttemptService) => Granted.LibraryWrite ?=> A
  ): A =
    TestDatabase.scratch("a4_attempts") { settings =>
      TestDatabase.opened(settings, Instance.Holder("a4-attempt-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val worklist = WorklistService(database.transactor, PostgresWorklistRepository(), clock)
        use(worklist, AttemptService(database.transactor, PostgresAttemptRepository(), worklist))(using
          Granted.LibraryWrite(Principal.Local)
        )
      }
    }
