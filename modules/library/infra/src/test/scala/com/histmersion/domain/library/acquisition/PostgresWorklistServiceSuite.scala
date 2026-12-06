package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.util.database.{Instance, TestDatabase}
import java.time.Clock

final class PostgresWorklistServiceSuite extends WorklistServiceContract:
  protected def withService[A](clock: Clock)(use: WorklistService => Granted.LibraryWrite ?=> A): A =
    TestDatabase.scratch("a4_worklist") { settings =>
      TestDatabase.opened(settings, Instance.Holder("a4-worklist-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        use(WorklistService(database.transactor, PostgresWorklistRepository(), clock))(using
          Granted.LibraryWrite(Principal.Local)
        )
      }
    }
