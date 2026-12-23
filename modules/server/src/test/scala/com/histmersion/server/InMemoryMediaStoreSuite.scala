package com.histmersion
package server

import domain.catalogue.events.GeometryCodec
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{CatalogueState, PictureCategoryService, Place, PlaceService}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.MediaState
import domain.media.assets.{Asset, AssetService, DisplayService, PictureService, PictureTarget, TargetFacts}
import domain.media.imports.{ImportService, MediaStore}
import util.database.SharedMemory
import util.identity.Ids
import util.jobs.{Job, JobService}

import java.util.Random

final class InMemoryMediaStoreSuite extends MediaStoreContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    InMemoryMediaStoreSuite.fixture(use)

object InMemoryMediaStoreSuite:
  def fixture[A](
      use: MediaStoreContract.Fixture => A,
      locations: Map[PictureTarget, TargetFacts.Location] = MediaStoreContract.locations
  ): A =
    val transactions = SharedMemory()
    val state = transactions.cell(MediaState.empty)
    val memory = new AssetService.Memory[MediaState]:
      def media(state: MediaState): MediaState = state
      def updated(state: MediaState, media: MediaState): MediaState = media
      def current(state: MediaState, source: Asset.Source): Either[Problems, Asset.Source] = Right(source)
      def touched(state: MediaState, source: Asset.Source, at: Asset.Time): Either[Problems, MediaState] = Right(state)
    val site = AssetService.Site(TestComposition.clock, Ids(TestComposition.clock, Random(19)), TestComposition.origin)
    val targets = TargetFacts.Known[MediaState](locations)
    val pictures = PictureService.InMemory(state, memory, targets, site)
    val displays = DisplayService.InMemory(state, memory, targets)
    val imports = ImportService.InMemory(state, memory, TestComposition.clock)
    val catalogue = transactions.cell(CatalogueState.empty)
    val places = PlaceService.InMemory(
      catalogue,
      GeometryCodec(),
      GazetteerService.ToleranceKm(10.0),
      candidates = Place.Search.Candidates(200)
    )
    val categories = PictureCategoryService.InMemory(catalogue)
    use(
      MediaStoreContract.Fixture(
        MediaStore.InMemory(state, pictures, displays, imports, categories),
        pictures,
        displays,
        imports,
        transactions,
        places,
        JobService.InMemory(
          transactions.cell(Map.empty[Id[Job], Job]),
          TestComposition.clock,
          Ids(TestComposition.clock, Random(177))
        )
      )
    )
