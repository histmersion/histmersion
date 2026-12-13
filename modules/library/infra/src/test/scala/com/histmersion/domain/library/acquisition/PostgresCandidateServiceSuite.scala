package com.histmersion
package domain.library.acquisition

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

import java.time.Clock

final class PostgresCandidateServiceSuite extends CandidateServiceContract:
  protected def withService[A](clock: Clock)(use: CandidateService => Granted.LibraryWrite ?=> A): A =
    TestDatabase.scratch("a4_candidates", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("a4-candidate-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val _ = database.transactor
          .write {
            val _ = sql"""INSERT INTO goals (slug, title, creator) VALUES
            (${"a4-goal"}, ${"Synthetic goal"}, ${"{\"kind\":\"unknown\"}"}::jsonb),
            (${"a4-other"}, ${"Other synthetic goal"}, ${"{\"kind\":\"unknown\"}"}::jsonb)""".update.written
            Right(())
          }
          .getOrElse(fail("goals fixture"))
        use(CandidateService(database.transactor, PostgresCandidateRepository(), clock))(using
          Granted.LibraryWrite(Principal.Local)
        )
      }
    }
