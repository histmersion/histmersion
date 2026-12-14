package com.histmersion
package server

import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository}
import domain.media.assets.{AssetRepo, AssetService, DisplayedRepo, DisplayService, PictureService, TargetFacts}
import domain.media.imports.{ImportStore, MediaStore}
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}

import java.util.Random

final class PostgresMediaStoreSuite extends MediaStoreContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    TestDatabase.scratch("media_store") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-store-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val origin = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val site = AssetService.Site(TestComposition.clock, Ids(TestComposition.clock, Random(19)), origin)
        val targets = TargetFacts.Known[Unit](MediaStoreContract.locations)
        val sources = PostgresSourceFacts(PostgresSourceRepository())
        val pictures = PictureService(database.transactor, AssetRepo(), sources, targets, site)
        val displays = DisplayService(database.transactor, AssetRepo(), DisplayedRepo(), sources, targets, site)
        val imports = ImportStore(database.transactor, TestComposition.clock)
        use(
          MediaStoreContract.Fixture(
            MediaStore(database.transactor, pictures, displays, imports),
            pictures,
            displays,
            imports,
            database.transactor
          )
        )
      }
    }
