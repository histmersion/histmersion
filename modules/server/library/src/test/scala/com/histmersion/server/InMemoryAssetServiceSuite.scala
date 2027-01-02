package com.histmersion
package server

import domain.kernel.problem.Problems
import domain.library.LibraryState
import domain.library.ingest.ConversionService
import domain.library.notes.NoteImportService
import domain.library.sources.{ArticleMentions, Body, Source, SourceService}
import domain.media.MediaState
import domain.media.assets.{Asset, AssetService, DisplayService, PictureService, ReadService, TargetFacts}
import domain.media.covers.{CoverCandidates, CoverService, OpenLibraryService, SourcePictures}
import domain.media.figures.{FigureService, IllustrationService}
import domain.media.imports.ImportService
import kernel.Like
import util.database.SharedMemory
import util.identity.Ids
import util.nonempty.NonEmptyVector

import java.time.{Clock, Duration}
import java.util.Random

open class InMemoryAssetServiceSuite extends AssetServiceContract:
  protected def folding: Like.Folding = Like.Folding.Unicode

  protected def withWorld[A](refusing: Boolean)(use: AssetServiceContract.World => A): A =
    val transactions = SharedMemory()
    val state = transactions.cell(LibraryState.empty)
    val library = Source.Media()
    val site = AssetService.Site(
      clock = Clock.offset(TestLibraryDefaults.clock, Duration.ofHours(1)),
      ids = Ids(TestLibraryDefaults.clock, Random(71)),
      origin = TestLibraryDefaults.origin
    )
    val memory = new AssetService.Memory[LibraryState]:
      def media(state: LibraryState): MediaState = library.media(state)
      def updated(state: LibraryState, media: MediaState): LibraryState = library.updated(state, media)
      def current(state: LibraryState, source: Asset.Source): Either[Problems, Asset.Source] =
        library.current(state, source)
      override def admitted(state: LibraryState, source: Asset.Source): Either[Problems, Asset.Source] =
        library.admitted(state, source)
      def touched(state: LibraryState, source: Asset.Source, at: Asset.Time): Either[Problems, LibraryState] =
        if refusing then Left(NonEmptyVector.one(Asset.Problem.MissingSource(source)))
        else library.touched(state, source, at)
    val sources = SourceService.InMemory(
      state,
      SourceService.Site(
        clock = TestLibraryDefaults.clock,
        passages = TestLibraryDefaults.passages,
        fullText = Body.Length(60000),
        chunk = Body.Length(4000),
        mentions = ArticleMentions.none,
        ids = Ids(TestLibraryDefaults.clock, Random(67)),
        origin = TestLibraryDefaults.origin
      )
    )
    val assets = AssetService.InMemory(state, memory, site)
    val pictures =
      PictureService.InMemory(state, memory, TargetFacts.Known[LibraryState](AssetServiceContract.locations), site)
    val displays =
      DisplayService.InMemory(state, memory, TargetFacts.Known[LibraryState](AssetServiceContract.locations))
    val imports = ImportService.InMemory(state, memory, site.clock)
    use(
      AssetServiceContract.World(
        sources = sources,
        conversion = ConversionService.InMemory(transactions, sources, assets),
        notes = NoteImportService.InMemory(transactions, sources, assets),
        assets = assets,
        pictures = pictures,
        displays = displays,
        reads = ReadService.InMemory(state, memory, folding),
        figures = FigureService.InMemory(state, library, site.clock),
        illustrations =
          IllustrationService.InMemory(transactions, assets, pictures, displays, SourceIllustrations(sources)),
        transactions = transactions,
        imports = imports,
        openLibrary = OpenLibraryService.InMemory(transactions, assets, pictures, displays, imports),
        sourcePictures = SourcePictures
          .InMemory(assets, OpenLibraryService.InMemory(transactions, assets, pictures, displays, imports)),
        coverCandidates = CoverCandidates.InMemory(state, library),
        cover = CoverService.InMemory(
          transactions,
          AssetService.InMemory(state, memory, site),
          PictureService
            .InMemory(state, memory, TargetFacts.Known[LibraryState](AssetServiceContract.locations), site),
          DisplayService.InMemory(state, memory, TargetFacts.Known[LibraryState](AssetServiceContract.locations))
        )
      )
    )
