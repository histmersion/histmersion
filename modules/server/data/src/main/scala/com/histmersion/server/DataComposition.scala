package com.histmersion
package server

import api.automation.models.{QuotaGuardInfo, QuotaGuardOperations}
import api.data.backup.BackupOperations
import api.data.checks.LintOperations
import api.data.exchange.{BundleOperations, MergeOperations}
import api.data.mirror.MirrorOperations
import api.data.storage.StorageOperations
import api.kernel.operation.{Catalogue, Command, Operation}
import api.media.covers.CoverOperations
import api.media.imports.ImportOperations
import domain.automation.data.MetaMirror
import domain.automation.models.QuotaGuardControllers
import domain.catalogue.checks.CatalogueChecks
import domain.catalogue.data.CatalogueFigures
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.library.checks.{LibraryChecks, PlacementChecks, SourcePlacesChecks}
import domain.library.data.LibraryFigures
import domain.library.notes.SourceMirror
import domain.media.assets.MediaChecks
import domain.media.covers.{CoverHandlers, CoverReports, CoverRun, CoversControllers}
import domain.media.imports.{ImportHandlers, ImportJobPresentation, ImportReports, ImportsControllers, MediaJobRunner}
import domain.research.articles.ResearchChecks
import domain.research.data.ResearchFigures
import domain.research.data.NoteMirror
import operations.registry.{Admission, Gated, Handlers, OperationReference, Tool}
import server.views.LintSubjects
import util.data.backup.BackupControllers
import util.data.backup.handlers.BackupHandlers
import util.data.checks.{LintControllers, LintReport, LintService}
import util.data.checks.handlers.CheckHandlers
import util.data.diagnostics.DiagnosticsService
import util.data.exchange.BundleControllers
import util.data.exchange.{
  BundleImportControllers,
  HistoryControllers,
  ImportedBundles,
  MergeApplyJobs,
  MergeControllers,
  YamlResolution
}
import util.data.exchange.handlers.BundleHandlers
import util.data.exchange.handlers.MergeHandlers
import util.data.mirror.{Mirror, MirrorControllers}
import util.data.mirror.handlers.MirrorHandlers
import util.data.storage.{StorageBudgets, StorageControllers, StorageFigures}
import util.data.storage.handlers.StorageHandlers
import util.database.{Savepoints, SharedTransactor}
import util.jobs.JobsControllers
import util.runtime.Live
import util.runtime.Response as StreamResponse

import hearth.kindlings.di.DI
import scribe.Logger
import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.sync.NettySyncServerOptions

import java.time.Clock

import scala.caps.SharedCapability

import server.data.Contributions
import util.data.registry.Registry as DataRegistry

final class DataComposition(
    val researching: ResearchComposition,
    private val clock: Clock,
    private val mediaTransactions: SharedTransactor & Savepoints,
    val backups: BackupWiring^,
    val bundles: BundleWiring^,
    val lintLimit: Live[LintReport.Limit],
    val maintenance: MaintenanceWiring^,
    val merges: MergeWiring^
) extends SharedCapability:
  export researching.{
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
  private[server] def options: NettySyncServerOptions = researching.options
  private[server] def admitted[Op[_, _]](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^
  )(using transport: StreamResponse.Transport): Vector[ServerEndpoint[Any, Identity]] =
    researching.admitted(catalogue, handlers)
  private[server] def servedWith(
      rest: Vector[ServerEndpoint[Any, Identity]],
      offered: Vector[Tool],
      pages: Vector[ServerEndpoint[Any, Identity]]
  ): Vector[ServerEndpoint[Any, Identity]] =
    researching.servedWith(rest = rest, offered = offered, pages = pages)
  private[server] def endpoints(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    researching.endpoints ++
      admitted[BackupOperations](BackupOperations, backupHandlers) ++
      admitted[BundleOperations](BundleOperations, bundleHandlers) ++
      admitted[MergeOperations](MergeOperations, mergeHandlers) ++
      admitted[StorageOperations](StorageOperations, storageHandlers) ++
      admitted[MirrorOperations](MirrorOperations, mirrorHandlers) ++
      admitted[LintOperations](LintOperations, lintHandlers) ++
      Vector(registry.gatedRest(QuotaGuardOperations, QuotaGuardOperations.Claude, quotaGuard)) ++
      admitted[ImportOperations](ImportOperations, importHandlers) ++
      admitted[CoverOperations](CoverOperations, coverHandlers)
  private[server] def tools: Vector[Tool] =
    researching.tools ++
      registry.tools[BackupOperations](BackupOperations, Tool.Rendering.of(BackupOperations)) ++
      registry.tools[BundleOperations](BundleOperations, Tool.Rendering.of(BundleOperations)) ++
      registry.tools[MergeOperations](MergeOperations, Tool.Rendering.of(MergeOperations)) ++
      registry.tools[StorageOperations](StorageOperations, Tool.Rendering.of(StorageOperations)) ++
      registry.tools[MirrorOperations](MirrorOperations, Tool.Rendering.of(MirrorOperations)) ++
      registry.tools[LintOperations](LintOperations, Tool.Rendering.of(LintOperations)) ++
      registry.tools[CoverOperations](CoverOperations, Tool.Rendering.of(CoverOperations)) ++
      registry.tools[ImportOperations](ImportOperations, Tool.Rendering.of(ImportOperations))
  private[server] def references: Vector[OperationReference] =
    researching.references ++
      registry.references(BackupOperations) ++
      registry.references(BundleOperations) ++
      registry.references(MergeOperations) ++
      registry.references(StorageOperations) ++
      registry.references(MirrorOperations) ++
      registry.references(LintOperations) ++
      registry.references(QuotaGuardOperations) ++
      registry.references(CoverOperations) ++
      registry.references(ImportOperations)
  lazy val listing: Command.Listing = Command.Listing(
    researching.listing.commands ++
      registry.commands[BackupOperations](BackupOperations) ++
      registry.commands[BundleOperations](BundleOperations) ++
      registry.commands[MergeOperations](MergeOperations) ++
      registry.commands[StorageOperations](StorageOperations) ++
      registry.commands[MirrorOperations](MirrorOperations) ++
      registry.commands[LintOperations](LintOperations) ++
      registry.commands[CoverOperations](CoverOperations) ++
      registry.commands[ImportOperations](ImportOperations)
  )
  lazy val requirements: Operation.Requirements = Operation.Requirements(
    researching.requirements.all ++ BackupOperations.requirements ++ BundleOperations.requirements ++
      MergeOperations.requirements ++ StorageOperations.requirements ++ MirrorOperations.requirements ++
      LintOperations.requirements ++ QuotaGuardOperations.requirements ++ CoverOperations.requirements ++
      ImportOperations.requirements
  )
  private[server] def served(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    servedWith(rest = endpoints, offered = tools, pages = articleRoutes.endpoints.toVector)
  lazy val backupControllers: BackupControllers =
    BackupControllers(backups.service, backups.jobs, backups.settings, clock, answers)
  lazy val backupHandlers: BackupHandlers = BackupHandlers(backupControllers, authorizer, backups.chunks)
  lazy val bundleControllers: BundleControllers =
    BundleControllers(bundles.service, bundles.origins, answers, bundles.permit)
  lazy val bundleHandlers: BundleHandlers =
    BundleHandlers(bundleControllers, authorizer, backups.chunks, importControllers)
  lazy val coverHandlers: CoverHandlers^ = CoverHandlers(coverControllers, coversControllers, authorizer)
  lazy val coversControllers: CoversControllers^ =
    val workers = new CoversControllers.Workers:
      def retained: CoverRun^ = coverRun()
    CoversControllers(workers, mediaRunner, CoverReports(answers), JobsControllers.info)
  lazy val diagnostics: DiagnosticsService = DiagnosticsService(
    DataComposition.dataRegistry,
    Vector(CatalogueFigures(events, places, periods), LibraryFigures(sources), ResearchFigures(articles)),
    physicalStats
  ).fold(problems => throw Problem.Raised(problems), identity)
  lazy val historyControllers: HistoryControllers = HistoryControllers(merges.history, merges.settings, answers)
  lazy val housekeepingJobs: Housekeeping.Jobs^ =
    Housekeeping.Jobs(
      backups.jobs,
      backups.settings,
      lintService,
      authorizer,
      queues,
      clock,
      new Housekeeping.Failures:
        def unrecorded(chore: Housekeeping.Chore, problems: Problems): Unit =
          Logger.root.error(
            s"housekeeping: the worklog line of ${chore.toString} was not written: ${problems.toString}"
          )
    )
  lazy val importControllers: BundleImportControllers =
    BundleImportControllers(
      ImportedBundles.backedUp(bundles.imports, backups.beforeMerge),
      bundles.service,
      mergeControllers,
      bundles.planning.settings,
      answers
    )
  lazy val importHandlers: ImportHandlers^ = ImportHandlers(importsControllers, authorizer)
  lazy val importsControllers: ImportsControllers^ =
    val settings = mediaImportSettings.current
    ImportsControllers(
      registeredMedia,
      mediaImports,
      mediaImportTargets,
      mediaRunner,
      new ImportReports(answers, ImportReports.Samples.lift.carried(settings.samples)),
      ImportsControllers
        .Limits(defaultLimit = settings.defaultLimit, maxLimit = settings.maxLimit, batch = settings.importBatch),
      JobsControllers.info,
      contributions
    )
  lazy val lintControllers: LintControllers = LintControllers(lintService, lintLimit)
  lazy val lintHandlers: CheckHandlers =
    CheckHandlers(lintControllers, LintSubjects(formatting, articleFormattingControllers, authorizer), authorizer)
  lazy val lintService: LintService = LintService(
    DataComposition.dataRegistry,
    Vector(
      CatalogueChecks(events, placeChecks),
      MediaChecks(licences),
      LibraryChecks(sourceChecks, PlacementChecks(findingChecks), SourcePlacesChecks(sourcePlaces)),
      ResearchChecks(auditControllers)
    )
  ).fold(problems => throw Problem.Raised(problems), identity)
  lazy val mediaRunner: MediaJobRunner^ =
    MediaJobRunner(jobs, ImportJobPresentation(), answers, maintenance.admission)
  lazy val mergeApplyJobs: MergeApplyJobs = MergeApplyJobs(
    merges.runs,
    bundles.applying.service(backups.beforeMerge),
    bundles.service,
    mergeControllers,
    bundles.planning.settings,
    merges.waitForRequest,
    authorizer,
    maintenance.admission,
    answers,
    clock,
    JobsControllers.info
  )
  lazy val mergeControllers: MergeControllers =
    MergeControllers(
      bundles.service,
      bundles.planning.service,
      merges.sessions,
      YamlResolution(),
      bundles.planning.settings,
      answers
    )
  lazy val mergeHandlers: MergeHandlers =
    MergeHandlers(mergeControllers, historyControllers, authorizer, importControllers, mergeApplyJobs)
  lazy val mirror: Mirror = Mirror(
    DataComposition.dataRegistry.mirror.map(_._2) :+ MetaMirror.files,
    Vector(
      SourceMirror(sources, libraryControllers),
      NoteMirror(articles, articleExports),
      MetaMirror(queues, goalControllers)
    )
  )
  lazy val mirrorControllers: MirrorControllers = MirrorControllers(mirror)
  lazy val mirrorHandlers: MirrorHandlers = MirrorHandlers(mirrorControllers, authorizer)
  lazy val quotaGuard: Gated[QuotaGuardInfo, QuotaGuardInfo.Reply]^ =
    val controller = modelSpending match
      case Some(spending) =>
        QuotaGuardControllers(runTokens, spending.pools, spending.plans, mediaTransactions, authorizer, clock)
      case None => QuotaGuardControllers.unavailable(runTokens, authorizer)
    val admission: Admission = requestAdmission
    new Gated[QuotaGuardInfo, QuotaGuardInfo.Reply]:
      def answer(
          input: QuotaGuardInfo,
          authorization: Option[Gated.Authorization],
          human: => Either[Problems, Principal]
      ): Either[Problems, QuotaGuardInfo.Reply] =
        admission(QuotaGuardOperations.operation(QuotaGuardOperations.Claude).id)(
          controller.answer(input, authorization, human)
        )
  lazy val storageControllers: StorageControllers^ =
    val budgets: Live[StorageBudgets] = storageBudgets
    StorageControllers(
      StorageFigures(
        storageReports,
        diagnostics,
        backups.service,
        new Live[StorageFigures.Settings]:
          def current: StorageFigures.Settings =
            StorageFigures.Settings(tables = budgets.current.tables, keep = backups.settings.current.keep)
        ,
        clock
      ),
      storageCache,
      budgets,
      backups.settings
    )
  lazy val storageHandlers: StorageHandlers^ = DI.wire[StorageHandlers]

object DataComposition:
  def dataRegistry: DataRegistry = Contributions.registered
