package com.histmersion
package server

import domain.library.sources.{PostgresCoverSources, PostgresSourceFacts, PostgresSourceRepository, Samples, SourceSeed}
import domain.media.assets.{AssetRepo, AssetService, DisplayedRepo, DisplayService, TargetFacts}
import domain.media.covers.CoverCandidateStore
import domain.media.imports.ImportStore
import util.database.{Instance, TestDatabase}
import util.identity.Ids

import java.util.Random

final class PostgresCoverCandidatesSuite extends CoverCandidatesContract:
  protected def fixture[A](use: CoverCandidatesContract.World => A): A =
    TestDatabase.scratch("cover_candidates", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("cover-candidates-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        assertEquals(
          database.transactor.write {
            val _ = SourceSeed.written(CoverCandidatesContract.library)
            Right(())
          },
          Right(())
        )
        val facts = PostgresSourceFacts(PostgresSourceRepository())
        val site =
          AssetService.Site(TestLibraryDefaults.clock, Ids(TestLibraryDefaults.clock, Random(19)), Samples.origin)
        use(
          CoverCandidatesContract.World(
            candidates = CoverCandidateStore(database.transactor, PostgresCoverSources()),
            sources = Samples.stored(database.transactor),
            assets = AssetService(database.transactor, AssetRepo(), facts, site),
            displays = DisplayService(
              database.transactor,
              AssetRepo(),
              DisplayedRepo(),
              facts,
              TargetFacts.Known[Unit](Map.empty),
              site
            ),
            imports = ImportStore(database.transactor, TestLibraryDefaults.clock),
            transactions = database.transactor
          )
        )
      }
    }
