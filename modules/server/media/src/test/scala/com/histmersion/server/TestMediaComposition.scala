package com.histmersion
package server

import config.media.{
  CardConfig,
  IiifConfig,
  IllustrationConfig,
  ImportConfig,
  LicenceConfig,
  MediaConfig,
  OpenLibraryConfig
}
import domain.automation.subjects.{SubjectService, SubjectState}
import domain.catalogue.events.GeometryCodec
import domain.catalogue.places.{CatalogueState, PictureCategoryService, PictureEquivalentsService}
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.media.MediaState
import domain.media.assets.{
  Asset,
  AssetService,
  CardService,
  DisplayService,
  FigureHeader,
  LicenceCheck,
  NewFigure,
  PictureControllers,
  PictureService,
  ReadService,
  TargetFacts
}
import domain.media.covers.{CoverCandidates, CoverFiles, CoverService, OpenLibraryService}
import domain.media.figures.{FigurePick, FigureService, IllustrationService}
import domain.media.imports.{ImportService, MediaStore}
import domain.media.links.{AssetLinkService, LinkAliases}
import kernel.Like
import operations.registry.Answers
import util.database.{SharedMemory, SharedState}
import util.runtime.Live
import util.settings.{Access, Roles}

import org.ekrich.config.Config

import java.time.Clock

object TestMediaComposition:
  final case class State[S](
      cell: SharedState[S],
      memory: AssetService.Memory[S],
      aliases: LinkAliases.Memory[S],
      figures: FigureService.Memory[S],
      covers: CoverCandidates.Memory[S]
  )

  def media(transactions: SharedMemory): State[MediaState] =
    State(
      transactions.cell(MediaState.empty),
      Alone,
      LinkAliases.Known[MediaState](Map.empty, Map.empty),
      AloneFigures,
      AloneCovers
    )

  private object Alone extends AssetService.Memory[MediaState]:
    def media(state: MediaState): MediaState = state
    def updated(state: MediaState, media: MediaState): MediaState = media
    def current(state: MediaState, source: Asset.Source): Either[Problems, Asset.Source] = Right(source)
    def touched(state: MediaState, source: Asset.Source, at: Asset.Time): Either[Problems, MediaState] = Right(state)

  private object AloneFigures extends FigureService.Memory[MediaState]:
    def media(state: MediaState): MediaState = state
    def updated(state: MediaState, media: MediaState): MediaState = media
    def licences(state: MediaState): Vector[FigureService.SourceLicence] = Vector.empty

  private object AloneCovers extends CoverCandidates.Memory[MediaState]:
    def media(state: MediaState): MediaState = state
    def keys(state: MediaState): Vector[CoverCandidates.Keys] = Vector.empty

  def noSources: IllustrationService.Sources = new IllustrationService.Sources:
    def markdown(source: Asset.Source): Either[Problems, FigurePick.Text] = Right(FigurePick.Text(""))

  def apply(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      answers: Answers = MediaAnswers(),
      subjects: SubjectService = SubjectService.InMemory(SharedState(SubjectState.empty))
  ): MediaComposition =
    val transactions: SharedMemory = SharedMemory()
    val catalogue: SharedState[CatalogueState] = transactions.cell(CatalogueState.empty)
    of(
      TestCatalogueComposition.of(
        TestAgentsComposition(reference, trusted, trustedAs, answers = answers, subjects = subjects),
        transactions,
        catalogue
      )(),
      transactions,
      media(transactions),
      catalogue,
      TestAgentsComposition.bundled(reference)
    )()

  def of[S](
      catalogueComposition: CatalogueComposition,
      transactions: SharedMemory,
      state: State[S],
      catalogue: SharedState[CatalogueState],
      bundled: Config
  )(
      compositionClock: Clock = TestMediaDefaults.clock,
      illustrationSources: IllustrationService.Sources = noSources,
      pageMaximum: Paging.Size = Paging.Size(500),
      storedAssets: Option[AssetService] = None,
      storedFigureLicences: Option[FigureService] = None,
      storedIllustrations: Option[IllustrationService] = None,
      storedCovers: Option[CoverService] = None,
      storedCards: Option[CardService] = None,
      storedCoverCandidates: Option[CoverCandidates] = None,
      storedCoverThumbnails: Option[NewFigure.Thumbnails^] = None,
      storedPictures: Option[PictureService] = None,
      storedMedia: Option[ReadService] = None,
      storedAssetLinks: Option[AssetLinkService] = None,
      storedLicences: Option[LicenceCheck] = None
  ): MediaComposition =
    val clock: Clock = TestMediaDefaults.clock
    val site: AssetService.Site = TestMediaDefaults.mediaSite
    val cell: SharedState[S] = state.cell
    val memory: AssetService.Memory[S] = state.memory
    val settings = MediaConfig.settings(bundled).fold(problem => throw AssertionError(problem.toString), identity)
    def fresh: PictureService = PictureService.InMemory(cell, memory, TargetFacts.Known[S](Map.empty), site)
    def assets: AssetService = storedAssets.fold(AssetService.InMemory(cell, memory, site))(identity)
    def pictures: PictureService = storedPictures.fold(fresh)(identity)
    def displays: DisplayService = DisplayService.InMemory(cell, memory, TargetFacts.Known[S](Map.empty))
    val thumbnails = storedCoverThumbnails match
      case Some(found) => found
      case None        => TestMediaDefaults.noThumbnails
    MediaComposition(
      catalogue = catalogueComposition,
      clock = compositionClock,
      cardPictures = storedCards.fold(
        CardService.InMemory(transactions, cell, memory, PictureEquivalentsService.InMemory(catalogue, GeometryCodec()))
      )(identity),
      cardSettings =
        Live.fixed(CardConfig.settings(bundled).fold(problem => throw AssertionError(problem.toString), identity)),
      coverCandidates = storedCoverCandidates.fold(CoverCandidates.InMemory(cell, state.covers))(identity),
      sourceDisplays = displays,
      openLibrary = OpenLibraryService.InMemory(
        transactions,
        AssetService.InMemory(cell, memory, site),
        fresh,
        displays,
        ImportService.InMemory(cell, memory, clock)
      ),
      openLibrarySettings = Live.fixed(
        OpenLibraryConfig.settings(bundled).fold(problem => throw AssertionError(problem.toString), identity)
      ),
      assetLinks = storedAssetLinks.fold(AssetLinkService.InMemory(cell, memory, state.aliases, site))(identity),
      assets = assets,
      figureMeasure = FigureHeader,
      figureLicences = storedFigureLicences.fold(FigureService.InMemory(cell, state.figures, clock))(identity),
      illustrations = storedIllustrations.fold(
        IllustrationService.InMemory(transactions, assets, pictures, displays, illustrationSources)
      )(identity),
      illustrationRules = Live.fixed(
        IllustrationConfig.settings(bundled).fold(problem => throw AssertionError(problem.toString), identity)
      ),
      illustrationThumbnails = thumbnails,
      covers = storedCovers.fold(CoverService.InMemory(transactions, assets, pictures, displays))(identity),
      coverFiles = CoverFiles(settings.media.maxBytes, thumbnails),
      assetLimit = settings.limits.assetBytes,
      mediaReads = storedMedia.fold(ReadService.InMemory(cell, memory, Like.Folding.Unicode))(identity),
      pictures = pictures,
      pictureLimits = PictureControllers.Limits.of(pageMaximum),
      imageSettings =
        Live.fixed(IiifConfig.settings(bundled).fold(problem => throw AssertionError(problem.toString), identity)),
      mediaImports = ImportService.InMemory(cell, memory, clock),
      mediaStore = MediaStore.InMemory(
        cell,
        fresh,
        displays,
        ImportService.InMemory(cell, memory, clock),
        PictureCategoryService.InMemory(catalogue)
      ),
      mediaImportSettings =
        Live.fixed(ImportConfig.settings(bundled).fold(problem => throw AssertionError(problem.toString), identity)),
      mediaLicences =
        Live.fixed(LicenceConfig.settings(bundled).fold(problem => throw AssertionError(problem.toString), identity)),
      licences = storedLicences.fold(LicenceCheck.InMemory(cell, memory))(identity)
    )
