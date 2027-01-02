package com.histmersion
package server

import config.media.{CoverConfig, IiifConfig, IllustrationConfig}
import config.settings.Layers
import domain.kernel.problem.Problems
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Plan}
import util.settings.Setting

import config.media.{CardConfig, ImportConfig, LicenceConfig, OpenLibraryConfig}
import config.plugins.PluginsConfig
import domain.media.assets.{
  AssetService,
  Bytes,
  CardService,
  DisplayService,
  FigureUploads,
  Iiif,
  IiifControllers,
  ImageRenderer,
  LicenceCheck,
  NewFigure,
  PictureControllers,
  PictureHandlers,
  PictureService,
  ReadService
}
import domain.media.assets.IiifControllers.Handlers as IiifHandlers
import domain.media.covers.{
  CoverCandidates,
  CoverChoice,
  CoverControllers,
  CoverFiles,
  CoverService,
  OpenLibrary,
  OpenLibraryService
}
import domain.media.figures.{FigurePick, FigureService, IllustrationService, LicenceControllers, LicenceHandlers}
import domain.media.imports.{ImportService, MediaHttp, MediaRequests, MediaStore, PluginRenditions}
import domain.media.links.{AssetLinkControllers as LinkControllers, AssetLinkService}
import domain.media.links.AssetLinkControllers.Handlers as LinkHandlers
import util.runtime.Live
import util.runtime.Response as StreamResponse
import api.kernel.operation.{Catalogue, Command, Operation}
import api.media.assets.IiifOperations
import api.media.figures.FigureOperations
import api.media.links.AssetLinkOperations
import api.media.pictures.PictureOperations
import operations.registry.{Handlers, OperationReference, Tool}
import org.ekrich.config.ConfigFactory
import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.sync.NettySyncServerOptions
import java.time.Clock
import scala.caps.SharedCapability

final class MediaComposition(
    val catalogue: CatalogueComposition,
    private val clock: Clock,
    val assetLimit: Bytes.Limit,
    val assetLinks: AssetLinkService,
    val assets: AssetService,
    val cardPictures: CardService,
    val cardSettings: Live[CardConfig],
    val coverCandidates: CoverCandidates,
    val coverFiles: CoverService.Files^,
    val covers: CoverService,
    val figureLicences: FigureService,
    val figureMeasure: NewFigure.Measure,
    val illustrationRules: Live[FigurePick.Rules],
    val illustrationThumbnails: NewFigure.Thumbnails^,
    val illustrations: IllustrationService,
    val imageSettings: Live[Iiif.Settings],
    val licences: LicenceCheck,
    val mediaImportSettings: Live[ImportConfig],
    val mediaImports: ImportService,
    val mediaLicences: Live[LicenceConfig],
    val mediaReads: ReadService,
    val mediaStore: MediaStore,
    val openLibrary: OpenLibraryService,
    val openLibrarySettings: Live[OpenLibraryConfig],
    val pictureLimits: PictureControllers.Limits,
    val pictures: PictureService,
    val sourceDisplays: DisplayService
) extends SharedCapability:
  export catalogue.{
    admitted as _,
    endpoints as _,
    listing as _,
    options as _,
    references as _,
    requirements as _,
    served as _,
    servedWith as _,
    tools as _,
    *
  }
  private[server] def options: NettySyncServerOptions = catalogue.options
  private[server] def admitted[Op[_, _]](
      operations: Catalogue[Op],
      handlers: Handlers[Op]^
  )(using transport: StreamResponse.Transport): Vector[ServerEndpoint[Any, Identity]] =
    catalogue.admitted(operations, handlers)
  private[server] def servedWith(
      rest: Vector[ServerEndpoint[Any, Identity]],
      offered: Vector[Tool],
      pages: Vector[ServerEndpoint[Any, Identity]]
  ): Vector[ServerEndpoint[Any, Identity]] =
    catalogue.servedWith(rest = rest, offered = offered, pages = pages)
  private[server] def endpoints(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    catalogue.endpoints ++
      admitted[PictureOperations](PictureOperations, pictureHandlers) ++
      admitted[FigureOperations](FigureOperations, licenceHandlers) ++
      admitted[IiifOperations](IiifOperations, iiifHandlers) ++
      admitted[AssetLinkOperations](AssetLinkOperations, assetLinkHandlers)
  private[server] def tools: Vector[Tool] =
    catalogue.tools ++
      registry.tools[PictureOperations](PictureOperations, Tool.Rendering.of(PictureOperations)) ++
      registry.tools[AssetLinkOperations](AssetLinkOperations, Tool.Rendering.of(AssetLinkOperations))
  private[server] def references: Vector[OperationReference] =
    catalogue.references ++
      registry.references(PictureOperations) ++
      registry.references(FigureOperations) ++
      registry.references(IiifOperations) ++
      registry.references(AssetLinkOperations)
  lazy val listing: Command.Listing = Command.Listing(
    catalogue.listing.commands ++
      registry.commands[PictureOperations](PictureOperations) ++
      registry.commands[FigureOperations](FigureOperations) ++
      registry.commands[AssetLinkOperations](AssetLinkOperations)
  )
  lazy val requirements: Operation.Requirements = Operation.Requirements(
    catalogue.requirements.all ++ PictureOperations.requirements ++ FigureOperations.requirements ++
      IiifOperations.requirements ++ AssetLinkOperations.requirements
  )
  private[server] def served(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    servedWith(rest = endpoints, offered = tools, pages = Vector.empty)
  lazy val assetLinkControllers: LinkControllers = LinkControllers(assetLinks)
  lazy val assetLinkHandlers: LinkHandlers = LinkHandlers(assetLinkControllers, authorizer)
  lazy val coverControllers: CoverControllers^ = CoverControllers(covers, coverFiles, pictureControllers)
  lazy val figureUploads: FigureUploads = FigureUploads(assets, figureMeasure, assetLimit)
  lazy val iiifControllers: IiifControllers = IiifControllers(assets, ImageRenderer, imageSettings)
  lazy val iiifHandlers: IiifHandlers = IiifHandlers(iiifControllers, authorizer)
  lazy val licenceControllers: LicenceControllers = LicenceControllers(figureLicences)
  lazy val licenceHandlers: LicenceHandlers = LicenceHandlers(licenceControllers, authorizer)
  lazy val pictureControllers: PictureControllers = PictureControllers(mediaReads, pictures, pictureLimits)
  lazy val pictureHandlers: PictureHandlers = PictureHandlers(pictureControllers, authorizer)
  lazy val registeredMedia: RegisteredMedia^ =
    val settings = mediaImportSettings
    val licences = mediaLicences
    val requests = new Live[MediaRequests]:
      def current: MediaRequests = settings.current.requests
    RegisteredMedia(
      plugins,
      PluginsConfig.of(ConfigFactory.empty, Map.empty),
      getClass.getClassLoader,
      pluginGuard,
      pluginHttp,
      clock,
      mediaStore,
      provider => Right(licences.current.licences(provider)),
      PluginRenditions.Limit.lift.carried(settings.current.maxBytes),
      requests,
      MediaHttp.waiting,
      illustrationThumbnails
    )
  lazy val remoteCovers: OpenLibrary.Fetch^ =
    val settings = openLibrarySettings
    val policy = new Live[MediaRequests]:
      def current: MediaRequests = settings.current.requests
    val http = new MediaHttp(pluginHttp, policy, clock, MediaHttp.waiting)
    new OpenLibrary.Fetch:
      def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
        val config = settings.current
        CoverFiles.Remote(config.remote, config.maxBytes, http).picture(key)

object MediaComposition:
  def cardSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[CardConfig]] =
    graph
      .node[CardConfig](
        Plan.Name("media.cards"),
        Vector.empty,
        Vector(Plan.Key("histmersion.media.same-site-km"), Plan.Key("histmersion.media.card-pictures"))
      )(building =>
        CardConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.card-pictures"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def mediaImportSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[ImportConfig]] =
    graph
      .node[ImportConfig](
        Plan.Name("media.imports"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.request-interval-ms"),
          Plan.Key("histmersion.media.timeout-seconds"),
          Plan.Key("histmersion.media.max-retries"),
          Plan.Key("histmersion.media.max-retry-after-seconds"),
          Plan.Key("histmersion.media.max-redirects"),
          Plan.Key("histmersion.media.default-limit"),
          Plan.Key("histmersion.media.max-limit"),
          Plan.Key("histmersion.media.import-batch"),
          Plan.Key("histmersion.media.samples"),
          Plan.Key("histmersion.media.max-bytes")
        )
      )(building =>
        ImportConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def mediaLicenceSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[LicenceConfig]] =
    graph
      .node[LicenceConfig](
        Plan.Name("media.licences"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.commons"),
          Plan.Key("histmersion.media.depicts"),
          Plan.Key("histmersion.media.met"),
          Plan.Key("histmersion.media.cleveland"),
          Plan.Key("histmersion.media.aic"),
          Plan.Key("histmersion.media.loc"),
          Plan.Key("histmersion.media.pleiades"),
          Plan.Key("histmersion.media.open-context"),
          Plan.Key("histmersion.media.smithsonian"),
          Plan.Key("histmersion.media.europeana"),
          Plan.Key("histmersion.media.collections")
        )
      )(building =>
        LicenceConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def openLibrarySettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[OpenLibraryConfig]] =
    graph
      .node[OpenLibraryConfig](
        Plan.Name("media.open-library"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.covers"),
          Plan.Key("histmersion.media.max-bytes"),
          Plan.Key("histmersion.media.timeout-seconds"),
          Plan.Key("histmersion.media.max-retries"),
          Plan.Key("histmersion.media.max-retry-after-seconds"),
          Plan.Key("histmersion.media.max-redirects")
        )
      )(building =>
        OpenLibraryConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.covers"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def illustrationSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[FigurePick.Rules]] =
    graph
      .node[FigurePick.Rules](
        Plan.Name("media.illustrations"),
        Vector.empty,
        Vector(Plan.Key("histmersion.media.illustrations"))
      )(building =>
        IllustrationConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.illustrations"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def coverSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[CoverConfig]] =
    graph
      .node[CoverConfig](
        Plan.Name("media.cover-upload"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.max-bytes"),
          Plan.Key("histmersion.media.thumb-px"),
          Plan.Key("histmersion.media.thumbnail-timeout-seconds")
        )
      )(building =>
        CoverConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def imageSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Iiif.Settings]] =
    graph
      .node[Iiif.Settings](
        Plan.Name("media.image"),
        Vector.empty,
        Vector(Plan.Key("histmersion.media.image"), Plan.Key("histmersion.server.public-url"))
      )(building =>
        IiifConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.image"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))
