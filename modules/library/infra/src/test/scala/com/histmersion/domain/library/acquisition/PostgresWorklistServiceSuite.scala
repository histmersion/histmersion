package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.{Instance, SharedTransactor, TestDatabase}

import java.time.Clock

final class PostgresWorklistServiceSuite extends WorklistServiceContract:
  protected def withService[A](clock: Clock)(use: WorklistService => Granted.LibraryWrite ?=> A): A =
    withOwners(clock)((first, _, _) => use(first))

  protected def withOwners[A](clock: Clock)(
      use: (WorklistService, WorklistService, SharedTransactor) => Granted.LibraryWrite ?=> A
  ): A =
    TestDatabase.scratch("a4_worklist") { settings =>
      TestDatabase.opened(settings, Instance.Holder("a4-worklist-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        use(
          WorklistService(database.transactor, PostgresWorklistRepository(), clock),
          WorklistService(database.transactor, PostgresWorklistRepository(), clock),
          database.transactor
        )(using
          Granted.LibraryWrite(Principal.Local)
        )
      }
    }
