package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.sources.SourceSeed
import com.histmersion.util.database.{Instance, TestDatabase}
import java.time.Clock

final class PostgresAssessmentServiceSuite extends AssessmentServiceContract:
  protected def withService[A](seeded: LibraryState, clock: Clock)(
      use: AssessmentService => Granted.LibraryWrite ?=> A
  ): A =
    TestDatabase.scratch("a1_assessments") { settings =>
      TestDatabase.opened(settings, Instance.Holder("a1-assessment-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val _ = database.transactor.write(Right(SourceSeed.written(seeded))).getOrElse(fail("the seed was refused"))
        use(AssessmentService(database.transactor, PostgresAssessmentRepository(), clock))(using
          Granted.LibraryWrite(Principal.Local)
        )
      }
    }
