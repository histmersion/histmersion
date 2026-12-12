package com.histmersion
package domain.library.collections

import domain.library.sources.{Samples, SourceService}
import util.database.{Instance, TestDatabase}

final class PostgresCollectionsSuite extends CollectionsContract:
  protected def withSources[A](use: SourceService => A): A =
    TestDatabase.scratch("collections", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("collections-contract")) { database =>
        val _ = database.migrate().fold(problems => fail(problems.toString), identity)
        use(Samples.stored(database.transactor))
      }
    }
