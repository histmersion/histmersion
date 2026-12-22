package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.LibraryState
import domain.library.sources.SourceSeed
import domain.library.sources.{Samples, SourceService}
import util.database.{Instance, SharedTransactor, TestDatabase}

import java.time.Clock

final class PostgresAssessmentServiceSuite extends AssessmentServiceContract:
  protected def withOwners[A](seeded: LibraryState, clock: Clock)(
      use: (SourceService, AssessmentService, SharedTransactor) => Granted.LibraryWrite ?=> A
  ): A =
    TestDatabase.scratch("a1_assessments") { settings =>
      TestDatabase.opened(settings, Instance.Holder("a1-assessment-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val _ = database.transactor.write(Right(SourceSeed.written(seeded))).getOrElse(fail("the seed was refused"))
        use(
          Samples.stored(database.transactor),
          AssessmentService(database.transactor, PostgresAssessmentRepository(), clock),
          database.transactor
        )(using
          Granted.LibraryWrite(Principal.Local)
        )
      }
    }
