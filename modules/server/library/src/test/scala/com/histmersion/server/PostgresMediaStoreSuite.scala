package com.histmersion
package server

import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{
  PictureCategoryService,
  Place,
  PlaceService,
  PostgresPictureCategories,
  PostgresPlaceRepository
}
import domain.kernel.time.Year
import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository}
import domain.media.assets.{
  AssetRepo,
  AssetService,
  DisplayedRepo,
  DisplayService,
  PictureService,
  PictureTarget,
  TargetFacts
}
import domain.media.imports.{ImportStore, MediaStore}
import util.database.{DatabaseSettings, Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}
import util.jobs.{JobService, PostgresJobRepository}

import munit.Assertions

import java.util.Random

final class PostgresMediaStoreSuite extends MediaStoreContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    PostgresMediaStoreSuite.fixture("media_store")(use)

object PostgresMediaStoreSuite extends Assertions:
  def fixture[A](
      suite: String,
      locations: Map[PictureTarget, TargetFacts.Location] = MediaStoreContract.locations,
      verify: DatabaseSettings -> Unit = _ => ()
  )(use: MediaStoreContract.Fixture => A): A =
    TestDatabase.scratch(suite) { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-store-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val origin = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val site = AssetService.Site(TestComposition.clock, Ids(TestComposition.clock, Random(19)), origin)
        val targets = TargetFacts.Known[Unit](locations)
        val sources = PostgresSourceFacts(PostgresSourceRepository())
        val pictures = PictureService(database.transactor, AssetRepo(), sources, targets, site)
        val displays = DisplayService(database.transactor, AssetRepo(), DisplayedRepo(), sources, targets, site)
        val imports = ImportStore(database.transactor, TestComposition.clock)
        val places = PlaceService(
          database.transactor,
          PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
          PlaceService.Site(Year(1800L), Place.Search.Candidates(200))
        )
        val categories = PictureCategoryService(database.transactor, PostgresPictureCategories())
        val result = use(
          MediaStoreContract.Fixture(
            MediaStore(database.transactor, pictures, displays, imports, categories),
            pictures,
            displays,
            imports,
            database.transactor,
            places,
            JobService(
              database.transactor,
              PostgresJobRepository(),
              TestComposition.clock,
              Ids(TestComposition.clock, Random(177))
            )
          )
        )
        verify(settings)
        result
      }
    }
