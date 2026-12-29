package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.automation.activity.ActivityControllers
import domain.automation.agents.{
  AgentGateway,
  AgentStateControllers,
  AgentStateService,
  Engine,
  LeaseService,
  LentTools,
  RunControllers,
  RunDocuments,
  RunFault,
  RunOptions,
  RunPrograms,
  RunRead,
  RunService,
  RunSteps,
  RunToken,
  RunWording,
  StepJournal,
  Toolbox
}
import domain.automation.approvals.{ApprovalControllers, ApprovalService}
import domain.automation.autopilot.{AutopilotAnswers, AutopilotControllers}
import domain.automation.goals.{GoalControllers, GoalRecordService, GoalService}
import domain.automation.managers.{Cron, Manager, ManagerAnswers, ManagerControllers, ManagerService, Steering}
import domain.automation.managers.hints.{HintBook, HintEffect, HintRecorder}
import domain.automation.models.{
  Admissions,
  Misread,
  ModelClients,
  ModelControllers,
  ModelPicker,
  ModelWording,
  PlanRefresh,
  ProviderControllers,
  Spending,
  ToolLoop
}
import domain.automation.scheduler.{SchedulerAnswers, SchedulerControllers, SchedulerService}
import domain.automation.worklists.{QueueControllers, QueueItem}
import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation
import domain.catalogue.gazetteer.{GazetteerAnswers, GazetteerLoader, GazetteerService}
import domain.catalogue.maptiles.{MapTilesAnswers, MapTileService}
import domain.catalogue.periods.HistoricalPeriod
import domain.catalogue.places.Place
import domain.kernel.principal.Principal
import domain.kernel.problem.Problem
import domain.kernel.time.Period
import domain.library.LibraryControllers
import domain.library.SourceProposalEffect
import domain.library.acquisition.{
  AcquireWording,
  Acquiring,
  Discovery,
  DiscoveryWording,
  Identifier,
  Scholarly,
  Sweeping,
  Worklist
}
import domain.library.citations.Edge
import domain.library.collections.{Collection, CollectionWording}
import domain.library.formatting.{Format, FormatWording}
import domain.library.ingest.{Controllers as IngestControllers, Ingest, Originals, Wording as IngestWording}
import domain.library.managers.{EnrichKind, WatchBacklog, WatchKind}
import domain.library.notes.{NotePublication, SourceNote}
import domain.library.search.Histogram
import domain.library.sources.{Deletion, Passages, Patch, Rename, Source}
import domain.library.workflows.{AcquisitionSweep, EnrichmentCheck, EnrichSource}
import domain.media.assets.{
  Asset,
  FigureControllers,
  FigureUploads,
  Iiif,
  IiifControllers,
  MediaWording,
  PictureControllers
}
import domain.media.covers.{CoversControllers, CoverService, SourcePictures}
import domain.media.figures.{FigureService, IllustrationService}
import domain.media.imports.{ImportProvider, ImportsControllers, ImportTarget, ImportWording, MediaJobRunner}
import domain.media.links.AssetLink
import domain.personal.{Bookmark, Note, Personal, ReadMark, Seen, Target}
import domain.research.articles.{Article, ArticlesControllers, Coverage, Draft, FilterEffect, ImportControllers}
import domain.research.articles.review.Ledger
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.Grant
import operations.registry.{Answers, RequestedCreator, Undecodable}
import plugin.api.Plugin
import util.basemap.{Basemap, BasemapAnswers}
import util.data.backup.{Backup, BackupControllers, LiveArchives, LiveRestore, Restore, StoredArchives}
import util.data.checks.CheckPlan
import util.data.exchange.{
  Bundle,
  BundleAnswers,
  History,
  MergeAnswers,
  MergeApply,
  MergeControllers,
  MergeEncoding,
  PlanQuestions,
  Resolution,
  Session
}
import util.data.maintenance.{Maintenance, Permit}
import util.database.{DatabaseProblem, Replacement, Statement}
import util.identity.Origin
import util.jobs.{Job, JobsAnswers, MergeApplyRuns, RunJobs}
import util.log.{LogAnswers, LogProblem}
import util.plugins.PluginSet
import util.plugins.RelinkRecord
import util.plugins.guard.PluginCall
import util.runtime.Graph
import util.runtime.Request
import util.settings.{Access, Restarter, Setting, Write}
import util.storage.{Location, StorageProblem}

import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class ServerAnswers extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case problem: ApprovalControllers.Problem => ApprovalControllers.wire(problem)
    case problem: ActivityControllers.Refused => ActivityControllers.wire(problem)
    case problem: ApprovalService.Refused     =>
      val (kind, message) = problem match
        case ApprovalService.Refused.Missing(id) => (WireProblem.Case("Missing"), s"no approval ${id.shown}")
        case ApprovalService.Refused.Decided(id) =>
          (WireProblem.Case("Decided"), s"approval ${id.shown} is already decided")
        case ApprovalService.Refused.Unreadable(id) =>
          (WireProblem.Case("Unreadable"), s"approval ${id.shown} has an unreadable stored proposal")
        case ApprovalService.Refused.Unsupported(kind) =>
          (WireProblem.Case("Unsupported"), s"no transactional effect for approval kind ${kind.shown}")
        case ApprovalService.Refused.MissingRun =>
          (WireProblem.Case("MissingRun"), "a blocking approval needs its run and step")
        case ApprovalService.Refused.RunsUnavailable =>
          (WireProblem.Case("RunsUnavailable"), "approval run facts are unavailable")
      ServerAnswers.entry(WireProblem.Group("approval"), kind, ServerAnswers.text(message))
    case SourceProposalEffect.Problem.Stale(citekey) =>
      ServerAnswers.entry(
        WireProblem.Group("approval"),
        WireProblem.Case("Stale"),
        ServerAnswers.text(s"source '${citekey.shown}' changed after the proposal")
      )
    case PluginCall.Problem.Failed(_, Plugin.Failure.Unreadable(reason)) =>
      ServerAnswers.entry(WireProblem.Group("plugin"), WireProblem.Case("Unreadable"), ServerAnswers.text(reason.plain))
    case PluginCall.Problem.Failed(_, Plugin.Failure.Refused(reason)) =>
      ServerAnswers.entry(WireProblem.Group("plugin"), WireProblem.Case("Refused"), ServerAnswers.text(reason.plain))
    case PluginCall.Problem.Failed(_, Plugin.Failure.Invalid(field)) =>
      ServerAnswers.entry(
        WireProblem.Group("plugin"),
        WireProblem.Case("Invalid"),
        ServerAnswers.text(s"the plugin refused the value of ${field.plain}: give a valid ${field.plain}")
      )
    case request: CoversControllers.Problem =>
      val (kind, message) = request match
        case CoversControllers.Problem.DryJob =>
          (WireProblem.Case("DryJob"), WireProblem.Text("a dry run answers at once: POST /api/media/covers"))
        case CoversControllers.Problem.BulkApply =>
          (
            WireProblem.Case("BulkApply"),
            WireProblem.Text("a run over every source is a job: POST /api/media/covers/job")
          )
        case CoversControllers.Problem.Stopped =>
          (WireProblem.Case("Stopped"), WireProblem.Text("the synchronous source pictures run stopped unexpectedly"))
      ServerAnswers.entry(WireProblem.Group("media"), kind, message)
    case SourcePictures.Problem.Changed(source) =>
      ServerAnswers.entry(
        WireProblem.Group("media"),
        WireProblem.Case("Changed"),
        ServerAnswers.text(
          s"the Calibre link of '${source.shown}' changed while its cover was being prepared; try again"
        )
      )
    case IllustrationService.Problem.Changed(source) =>
      ServerAnswers.entry(
        WireProblem.Group("media"),
        WireProblem.Case("Changed"),
        ServerAnswers.text(
          s"the figures or converted text of '${source.shown}' changed while its illustration was being prepared; try again"
        )
      )
    case cover: CoverService.Problem   => MediaWording.cover(cover)
    case FigureService.Problem.Changed =>
      ServerAnswers.entry(
        WireProblem.Group("media"),
        WireProblem.Case("Changed"),
        WireProblem.Text("the eligible figures changed while their licences were being filled; try again")
      )
    case request: ImportsControllers.Problem  => ImportWording.request(request)
    case provider: ImportProvider.Problem     => ImportWording.provider(provider)
    case model: ModelClients.Problem          => ModelWording.problem(model)
    case spent: Spending.Problem              => ModelWording.spending(spent)
    case admitted: Admissions.Problem         => ModelWording.spending(admitted)
    case misread: Misread                     => ModelWording.spending(misread)
    case picked: ModelPicker.Problem          => ModelWording.spending(picked)
    case refreshed: PlanRefresh.Problem       => ModelWording.refresh(refreshed)
    case asked: ModelControllers.Problem      => ModelWording.controllers(asked)
    case probed: ProviderControllers.Problem  => ModelWording.providers(probed)
    case answer: ToolLoop.Problem             => ModelWording.undecoded(answer)
    case target: ImportTarget.Problem         => ImportWording.target(target)
    case job: MediaJobRunner.Problem          => ImportWording.job(job)
    case image: Iiif.Problem                  => MediaWording.iiif(image)
    case image: IiifControllers.Problem       => MediaWording.iiifRequest(image)
    case Histogram.Refusal.UnknownGrouping(_) =>
      ServerAnswers.library(LibraryControllers.Problem.Malformed(Histogram.AxisWord.typeName))
    case Grant.Problem.NotPermitted(Principal.Anonymous, _) =>
      ServerAnswers.entry(
        WireProblem.Group("access"),
        WireProblem.Case("KeyRequired"),
        WireProblem.Text("this is not public: send the API key, or open a session with it")
      )
    case Grant.Problem.NotPermitted(_, _) =>
      ServerAnswers.entry(
        WireProblem.Group("grant"),
        WireProblem.Case("NotPermitted"),
        WireProblem.Text("the request is not permitted to do this")
      )
    case Undecodable(input, failure)                 => ServerAnswers.undecodable(input, failure)
    case refused: Backup.Refused                     => ServerAnswers.backup(refused)
    case refused: Bundle.Refused                     => BundleAnswers.wire(refused)
    case refused: MergeApply.Refused                 => MergeAnswers.wire(refused)
    case refused: MergeApplyRuns.Refused             => JobsAnswers.wire(refused)
    case refused: History.Refused                    => MergeAnswers.wire(refused)
    case refused: Session.Refused                    => MergeAnswers.wire(refused)
    case refused: MergeControllers.Refused           => MergeAnswers.wire(refused)
    case refused: Resolution.Refused                 => MergeAnswers.wire(refused)
    case refused: PlanQuestions.Refused              => MergeAnswers.wire(refused)
    case refused: MergeEncoding.Historical.Unexposed => MergeAnswers.wire(refused)
    case Origin.Problem.ConcurrentLabel              =>
      ServerAnswers.entry(
        WireProblem.Group("instance"),
        WireProblem.Case("ConcurrentLabel"),
        WireProblem.Text("the instance label changed; read it before trying again")
      )
    case Origin.Problem.Unset =>
      ServerAnswers.entry(
        WireProblem.Group("instance"),
        WireProblem.Case("Unset"),
        WireProblem.Text("the instance identity is not recorded")
      )
    case Request.Refused.Closed =>
      ServerAnswers.entry(
        WireProblem.Group("http"),
        WireProblem.Case("Closed"),
        WireProblem.Text("the incoming request is closed")
      )
    case Request.Refused.Disconnected =>
      ServerAnswers.entry(
        WireProblem.Group("http"),
        WireProblem.Case("Disconnected"),
        WireProblem.Text("the incoming request disconnected")
      )
    case refused: Maintenance.Refused         => ServerAnswers.maintenance(refused)
    case refused: ManagerService.Refused      => ManagerAnswers.manager(refused)
    case refused: Steering.Refused            => ManagerAnswers.steering(refused)
    case refused: ManagerControllers.Refused  => ManagerAnswers.controllers(refused)
    case refused: Manager.Config.Refused      => ManagerAnswers.settings(refused)
    case refused: Cron.Refused                => ManagerAnswers.cron(refused)
    case EnrichKind.Refused.NotSource(target) =>
      ServerAnswers.entry(
        WireProblem.Group("managers"),
        WireProblem.Case("NotSource"),
        ServerAnswers.text(s"'${target.shown}' is no source")
      )
    case EnrichKind.Refused.Unknown(target) =>
      ServerAnswers.entry(
        WireProblem.Group("managers"),
        WireProblem.Case("Unknown"),
        ServerAnswers.text(s"'${target.shown}' is no source, article or goal")
      )
    case WatchKind.Refused.Unknown(target) =>
      ServerAnswers.entry(
        WireProblem.Group("managers"),
        WireProblem.Case("Unwatched"),
        ServerAnswers.text(s"'${target.shown}' is neither a goal nor a DOI")
      )
    case WatchBacklog.Refused.NoWatcher =>
      ServerAnswers.entry(
        WireProblem.Group("managers"),
        WireProblem.Case("NoWatcher"),
        ServerAnswers.text("only a watcher's sweep parks a work in the ingest backlog")
      )
    case refused: HintEffect.Refused           => ManagerAnswers.hint(refused)
    case refused: HintBook.Refused             => ManagerAnswers.book(refused)
    case refused: HintRecorder.Refused         => ManagerAnswers.recorder(refused)
    case refused: SchedulerService.Refused     => SchedulerAnswers.service(refused)
    case refused: SchedulerControllers.Refused => SchedulerAnswers.controllers(refused)
    case refused: AutopilotControllers.Refused => AutopilotAnswers.controllers(refused)
    case Composition.Unconfigured.Scheduler    =>
      ServerAnswers.entry(
        WireProblem.Group("scheduler"),
        WireProblem.Case("Unconfigured"),
        WireProblem.Text("the scheduler is not configured: the managers' tick needs it")
      )
    case Permit.Refused.Busy =>
      ServerAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("Busy"),
        WireProblem.Text("another backup or maintenance operation holds the exclusive permit")
      )
    case Restore.Notice(line) =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Warning"),
        WireProblem.Text.lift.carried(line)
      )
    case Permit.Refused.Reused | Restore.Refused.Reused =>
      ServerAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("Reused"),
        WireProblem.Text("this prepared operation has already completed or was cancelled")
      )
    case Restore.Refused.Changed(_) =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Changed"),
        WireProblem.Text("the archive changed after validation; restore did not start")
      )
    case Restore.Refused.ToolFailed(_) =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("ToolFailed"),
        WireProblem.Text("pg_restore failed; inspect the database and recovery problems before retrying")
      )
    case Restore.Refused.Failed(_, errors) =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Failed"),
        ServerAnswers.text(
          s"pg_restore could not load the archive completely; the live database is unchanged: ${errors.mkString(" | ")}"
        )
      )
    case Restore.Kept(replaced) =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Kept"),
        ServerAnswers.text(
          s"the database this restore replaced is kept as '$replaced' until the next restore drops it; to free its space sooner, once the restored data looks right, run DROP DATABASE \"$replaced\" in psql connected to another database of the same server"
        )
      )
    case Replacement.Refused.UnsupportedName =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("UnsupportedName"),
        WireProblem.Text("restore needs a database name of letters, digits and underscores")
      )
    case Replacement.Refused.Occupied(name) =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Occupied"),
        ServerAnswers.text(s"a database named '$name' exists and was not made by a restore; rename or drop it first")
      )
    case Replacement.Refused.Incomplete(missing) =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Incomplete"),
        ServerAnswers.text(
          s"the restored copy lacks objects the archive lists; the live database is unchanged: ${missing.mkString(", ")}"
        )
      )
    case Replacement.Refused.SchemaAhead(found, known) =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("SchemaAhead"),
        ServerAnswers.text(
          s"the archive's schema $found is newer than this app's $known; the live database is unchanged"
        )
      )
    case DatabaseProblem.SchemaBehind(found, required) =>
      ServerAnswers.entry(
        WireProblem.Group("database"),
        WireProblem.Case("SchemaBehind"),
        ServerAnswers.text(
          s"the schema $found is older than $required, the oldest this app reads"
        )
      )
    case LiveRestore.Refused.ToolMissing =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("ToolMissing"),
        WireProblem.Text("pg_restore was not found in the configured tool directory or search path")
      )
    case LiveRestore.Refused.Timeout =>
      ServerAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Timeout"),
        WireProblem.Text("the restore deadline must be positive")
      )
    case DatabaseProblem.Quiescing =>
      ServerAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("Quiescing"),
        WireProblem.Text("the database is draining for maintenance; try again after it resumes")
      )
    case DatabaseProblem.Fenced =>
      ServerAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("Fenced"),
        WireProblem.Text("this worker belongs to the database state before maintenance and cannot write")
      )
    case DatabaseProblem.WritesInFlight(_) =>
      ServerAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("WritesInFlight"),
        WireProblem.Text("the drain deadline expired; restore did not start and database admission resumed")
      )
    case BackupControllers.Problem.NoBackup =>
      ServerAnswers.entry(
        WireProblem.Group("backup"),
        WireProblem.Case("NoBackup"),
        WireProblem.Text("no backup has run since the server started")
      )
    case LiveArchives.Refused.ToolMissing =>
      ServerAnswers.entry(
        WireProblem.Group("backup"),
        WireProblem.Case("ToolMissing"),
        WireProblem.Text("pg_dump was not found in the configured tool directory or search path")
      )
    case LiveArchives.Refused.Timeout =>
      ServerAnswers.entry(
        WireProblem.Group("backup"),
        WireProblem.Case("Timeout"),
        WireProblem.Text("the backup deadline must be positive")
      )
    case StoredArchives.Failed(_, _) =>
      ServerAnswers.entry(
        WireProblem.Group("backup"),
        WireProblem.Case("ToolFailed"),
        WireProblem.Text("pg_dump failed; no archive was published or pruned")
      )
    case access: Access.Problem      => ServerAnswers.access(access)
    case setting: Setting.Problem    => ServerAnswers.setting(setting)
    case write: Write.Problem        => ServerAnswers.write(write)
    case Restarter.Problem.NoService =>
      ServerAnswers.entry(
        WireProblem.Group("settings"),
        WireProblem.Case("NoService"),
        WireProblem.Text("this server runs under no service that would start it again; restart it by hand")
      )
    case Graph.Problem.Closed =>
      ServerAnswers.entry(
        WireProblem.Group("server"),
        WireProblem.Case("Closed"),
        WireProblem.Text("the server is stopping and takes no new settings")
      )
    case problem: Worklist.Problem     => ServerAnswers.worklist(problem)
    case asked: Identifier.Problem     => DiscoveryWording.identifier(asked)
    case asked: Discovery.Problem      => DiscoveryWording.discovery(asked)
    case upstream: Scholarly.Problem   => DiscoveryWording.scholarly(upstream)
    case acquiring: Acquiring.Problem  => AcquireWording.problem(acquiring)
    case Sweeping.Problem.GoalRequired =>
      ServerAnswers.entry(
        WireProblem.Group("candidates"),
        WireProblem.Case("GoalRequired"),
        WireProblem.Text("goal is required")
      )
    case collection: Collection.Problem      => CollectionWording.problem(collection)
    case owner: Personal.Problem             => ServerAnswers.owner(owner)
    case target: Target.Problem              => ServerAnswers.target(target)
    case missing: Bookmark.Problem           => ServerAnswers.bookmark(missing)
    case note: Note.Problem                  => ServerAnswers.note(note)
    case mark: ReadMark.Problem              => ServerAnswers.reading(mark)
    case board: Seen.Problem                 => ServerAnswers.seen(board)
    case period: Period.Problem              => ServerAnswers.period(period)
    case problem: HistoricalPeriod.Problem   => ServerAnswers.cataloguePeriod(problem)
    case place: Place.Problem                => ServerAnswers.cataloguePlace(place)
    case event: Event.Problem                => ServerAnswers.catalogueEvent(event)
    case attestation: Attestation.Problem    => ServerAnswers.catalogueAttestation(attestation)
    case gazetteer: GazetteerService.Problem => GazetteerAnswers.wire(gazetteer)
    case loader: GazetteerLoader.Problem     => GazetteerAnswers.wire(loader)
    case source: Source.Problem              => ServerAnswers.source(source)
    case refused: Format.Refused             =>
      ServerAnswers.entry(
        WireProblem.Group("formatting"),
        WireProblem.Case("Strict"),
        WireProblem.Text.lift.carried(FormatWording.refused(refused))
      )
    case noted: SourceNote.Problem             => ServerAnswers.note(noted)
    case noted: NotePublication.Problem        => ServerAnswers.note(noted)
    case patched: Patch.Problem                => ServerAnswers.patched(patched)
    case linked: Edge.Problem                  => ServerAnswers.edge(linked)
    case renamed: Rename.Problem               => ServerAnswers.renamed(renamed)
    case deletion: Deletion.Problem            => ServerAnswers.deleted(deletion)
    case found: Passages.Problem               => ServerAnswers.passages(found)
    case upload: Ingest.Problem                => IngestWording.problem(upload)
    case stored: Originals.Problem             => IngestWording.original(stored)
    case request: IngestControllers.Problem    => IngestWording.request(request)
    case asked: LibraryControllers.Problem     => ServerAnswers.library(asked)
    case asset: Asset.Problem                  => MediaWording.asset(asset)
    case link: AssetLink.Problem               => MediaWording.link(link)
    case creator: RequestedCreator.Problem     => RequestedCreator.wire(creator)
    case asked: PictureControllers.Problem     => MediaWording.request(asked)
    case asked: FigureControllers.Problem      => MediaWording.figure(asked)
    case upload: FigureUploads.Problem         => MediaWording.upload(upload)
    case asked: ArticlesControllers.Problem    => ServerAnswers.research(asked)
    case ImportControllers.Problem.Frontmatter =>
      ServerAnswers.entry(
        WireProblem.Group("article"),
        WireProblem.Case("Frontmatter"),
        WireProblem.Text("no YAML frontmatter in the note")
      )
    case ImportControllers.Problem.OldSlug(slug, current) =>
      ServerAnswers.entry(
        WireProblem.Group("article"),
        WireProblem.Case("OldSlug"),
        ServerAnswers.text(
          s"'${slug.shown}' was renamed to '${current.shown}' — import the note under '${current.shown}' instead"
        )
      )
    case missing: Article.Problem                   => ServerAnswers.article(missing)
    case covered: Coverage.Problem                  => ServerAnswers.coverage(covered)
    case recorded: FilterEffect.Refused             => ServerAnswers.filterRecorded(recorded)
    case unreadable: Ledger.Problem                 => ServerAnswers.ledger(unreadable)
    case drafted: Draft.Problem                     => ServerAnswers.draft(drafted)
    case statement: Statement.Problem               => ServerAnswers.statement(statement)
    case DatabaseProblem.QueryRoleUnavailable(_, _) =>
      ServerAnswers.entry(
        WireProblem.Group("query"),
        WireProblem.Case("RoleUnavailable"),
        WireProblem.Text("the read-only query role is unavailable or incompletely provisioned")
      )
    case DatabaseProblem.Unreadable(table, column) =>
      ServerAnswers.entry(
        WireProblem.Group("database"),
        WireProblem.Case("Unreadable"),
        Sentence.unreadable(table, column)
      )
    case DatabaseProblem.UncorrectedSpan(table, column) =>
      ServerAnswers.entry(
        WireProblem.Group("database"),
        WireProblem.Case("UncorrectedSpan"),
        Sentence.uncorrected(table, column)
      )
    case lint: CheckPlan.Problem                => ServerAnswers.lint(lint)
    case refused: GoalRecordService.Refused     => ServerAnswers.goal(refused)
    case asked: GoalControllers.Problem         => ServerAnswers.goal(asked)
    case refused: GoalService.Refused           => ServerAnswers.goal(refused)
    case AgentStateService.Refused.Missing(key) =>
      ServerAnswers.entry(
        WireProblem.Group("agentState"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"no agent state record key '${key.shown}'")
      )
    case AgentStateControllers.Problem.NotJson(value) =>
      ServerAnswers.entry(
        WireProblem.Group("agentState"),
        WireProblem.Case("NotJson"),
        ServerAnswers.text(s"value is not a JSON document the store can hold: ${value.shown.take(80)}")
      )
    case AgentStateControllers.Problem.LongNumber(most) =>
      ServerAnswers.entry(
        WireProblem.Group("agentState"),
        WireProblem.Case("LongNumber"),
        ServerAnswers.text(
          s"value holds a number of more than ${most.shown} digits written out in full (agents.state.number-digits)"
        )
      )
    case AgentStateControllers.Problem.TooLarge(most) =>
      ServerAnswers.entry(
        WireProblem.Group("agentState"),
        WireProblem.Case("TooLarge"),
        ServerAnswers.text(s"value is larger than ${most.shown} bytes as sent or as stored (agents.state.max-bytes)")
      )
    case QueueControllers.Problem.UnknownList(list) =>
      ServerAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("UnknownList"),
        ServerAnswers.text(s"unknown queue list '${list.shown}' — one of: acquire, tasks, log")
      )
    case QueueControllers.Problem.AcquisitionList =>
      ServerAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("AcquisitionList"),
        ServerAnswers.text("the acquisition list is listed and added to by acquire_list and acquire_add")
      )
    case QueueControllers.Problem.UnknownStatus(word) =>
      ServerAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("UnknownStatus"),
        ServerAnswers.text(s"unknown queue item status '${word.shown}' (one of: open, done, note)")
      )
    case QueueControllers.Problem.UnknownActor(word) =>
      ServerAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("UnknownActor"),
        ServerAnswers.text(s"unknown queue item actor '${word.shown}' (one of: person, agents)")
      )
    case QueueItem.Refused.Missing(id) =>
      ServerAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"no queue item id '${id.shown}'")
      )
    case QueueItem.Refused.BlankText =>
      ServerAnswers.entry(WireProblem.Group("queue"), WireProblem.Case("BlankText"), ServerAnswers.text("text: empty"))
    case SeedControllers.Problem.Unconfigured =>
      ServerAnswers.entry(
        WireProblem.Group("seed"),
        WireProblem.Case("Unconfigured"),
        WireProblem.Text("the server has no corpus folder: set histmersion.corpus.dir (HISTMERSION_CORPUS_DIR)")
      )
    case SeedControllers.Problem.Outside =>
      ServerAnswers.entry(
        WireProblem.Group("seed"),
        WireProblem.Case("Outside"),
        WireProblem.Text("the folder is not inside the server's corpus folder")
      )
    case StorageProblem.Absent(Location.CorpusFolder, root) =>
      ServerAnswers.entry(
        WireProblem.Group("storage"),
        WireProblem.Case("Absent"),
        ServerAnswers.text(s"not a directory on the server: ${root.shown}")
      )
    case StorageProblem.Missing(Location.CorpusFolder, key) =>
      ServerAnswers.entry(
        WireProblem.Group("storage"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"not on the server: ${key.shown}")
      )
    case StorageProblem.NotADirectory(Location.CorpusFolder, key) =>
      ServerAnswers.entry(
        WireProblem.Group("storage"),
        WireProblem.Case("NotADirectory"),
        ServerAnswers.text(s"not a directory on the server: ${key.shown}")
      )
    case tile: MapTileService.Problem         => MapTilesAnswers.wire(tile)
    case basemap: Basemap.Problem             => BasemapAnswers.wire(basemap)
    case job: Job.Problem                     => JobsAnswers.wire(job)
    case control: Job.Control.Problem         => JobsAnswers.wire(control)
    case logged: LogProblem                   => LogAnswers.wire(logged)
    case token: RunToken.Refused              => ServerAnswers.runToken(token)
    case run: RunDocuments.Refused            => RunWording.document(run)
    case run: RunFault                        => RunWording.fault(run)
    case run: RunControllers.Refused          => RunWording.request(run)
    case run: RunOptions.Refused              => RunWording.options(run)
    case EnrichSource.Refused.NoText(citekey) =>
      ServerAnswers.entry(
        WireProblem.Group("library"),
        WireProblem.Case("NoText"),
        ServerAnswers.text(s"[[${citekey.shown}]] has no stored text to enrich; ingest its text first")
      )
    case AcquisitionSweep.Refused.BacklogUnavailable =>
      ServerAnswers.entry(
        WireProblem.Group("library"),
        WireProblem.Case("BacklogUnavailable"),
        ServerAnswers.text("the ingest backlog is not connected")
      )
    case AcquisitionSweep.Refused.CandidateLimit =>
      ServerAnswers.entry(
        WireProblem.Group("library"),
        WireProblem.Case("CandidateLimit"),
        ServerAnswers.text("the candidate limit must be positive")
      )
    case AcquisitionSweep.Refused.NoLegalCopy(doi) =>
      ServerAnswers.entry(
        WireProblem.Group("NotFound"),
        WireProblem.Case("Copy"),
        ServerAnswers.text(s"no legal copy of ${doi.shown} was found")
      )
    case run: RunPrograms.Refused                  => RunWording.program(run)
    case run: RunRead.Refused                      => RunWording.read(run)
    case run: Engine.Refused                       => RunWording.engine(run)
    case run: RunService.Refused                   => RunWording.state(run)
    case RunSteps.Refused.Declined(_, _, problems) =>
      ServerAnswers.entry(
        WireProblem.Group("run"),
        WireProblem.Case("AtStep"),
        ServerAnswers.text(problems.toVector.map(problem => wire(problem).text.shown).mkString("; "))
      )
    case problem: EnrichmentCheck.Refused =>
      ServerAnswers.entry(
        WireProblem.Group("content"),
        WireProblem.Case("Proposal"),
        WireProblem.Text.lift.carried(EnrichmentCheck.Refused.sentence(problem))
      )
    case run: RunSteps.Refused                      => RunWording.checkpoint(run)
    case run: StepJournal.Refused                   => RunWording.attempt(run)
    case run: LeaseService.Refused                  => RunWording.lease(run)
    case run: RunJobs.Refused                       => RunWording.stored(run)
    case lent: Toolbox.Refused                      => ServerAnswers.toolbox(lent)
    case AgentGateway.Refused.Undefined(definition) =>
      ServerAnswers.entry(
        WireProblem.Group("agent"),
        WireProblem.Case("Undefined"),
        ServerAnswers.text(s"the run token's agent '${definition.shown}' has no definition on this server")
      )
    case LentTools.Problem.Unrouted =>
      ServerAnswers.entry(
        WireProblem.Group("agent"),
        WireProblem.Case("Unrouted"),
        WireProblem.Text("the agent endpoint is /mcp/agent or /mcp/agent/<agent>")
      )
    case PluginSet.Problem.UnclaimedSettings(plugin) =>
      ServerAnswers.entry(
        WireProblem.Group("plugin"),
        WireProblem.Case("UnclaimedSettings"),
        ServerAnswers.text(
          s"settings for `${plugin.plain}`, a plugin that is not installed: ignored; remove or rename the block"
        )
      )
    case PluginSet.Problem.NotInstalled(plugin) =>
      ServerAnswers.entry(
        WireProblem.Group("plugin"),
        WireProblem.Case("NotInstalled"),
        ServerAnswers.text(s"`${plugin.plain}` is not installed")
      )
    case PluginSet.Problem.Unapproved(plugin, digest) =>
      ServerAnswers.entry(
        WireProblem.Group("plugins"),
        WireProblem.Case("Unapproved"),
        ServerAnswers.text(
          s"the grants of ${plugin.shown} (sha256:${digest.shown}) are not approved: " +
            s"run `histmersion plugin approve ${plugin.shown}`"
        )
      )
    case PluginSet.Problem.Unpassable(plugin, key, variable) =>
      ServerAnswers.entry(
        WireProblem.Group("plugins"),
        WireProblem.Case("Unpassable"),
        ServerAnswers.text(
          s"${plugin.shown}'s ${key.shown} names the variable ${variable.shown}, which is no plugin secret: " +
            "name a HISTMERSION_PLUGIN_SECRET_ variable, or list it in plugin-host.secret-variables"
        )
      )
    case RelinkRecord.Problem.Unreadable =>
      ServerAnswers.entry(
        WireProblem.Group("plugins"),
        WireProblem.Case("UnreadableRecord"),
        WireProblem.Text(
          "bin/histmersion-server.plugin-set.json is not a plugin-set record: relink with `histmersion plugin rebuild`"
        )
      )
    case _ => ServerAnswers.unclassified

object ServerAnswers:
  def unclassified: WireProblem =
    entry(
      WireProblem.Group("server"),
      WireProblem.Case("Unclassified"),
      WireProblem.Text("the server met a problem it has no words for")
    )

  private def runToken(problem: RunToken.Refused): WireProblem =
    val group = WireProblem.Group("agent")
    problem match
      case RunToken.Refused.Unauthenticated =>
        entry(
          group,
          WireProblem.Case("Unauthenticated"),
          WireProblem.Text("the agent endpoint needs a live run token: Authorization: Bearer hmrt_…")
        )
      case RunToken.Refused.OtherAgent(holder, asked) =>
        entry(
          group,
          WireProblem.Case("OtherAgent"),
          text(s"the run token is ${holder.shown}'s, not ${asked.shown}'s")
        )

  private def toolbox(problem: Toolbox.Refused): WireProblem =
    val group = WireProblem.Group("agent")
    problem match
      case Toolbox.Refused.NotOffered(name, offered) =>
        entry(
          group,
          WireProblem.Case("NotOffered"),
          text(s"the tool ${name.shown} is not this agent's; it has: ${offered.map(_.shown).mkString(", ")}")
        )
      case Toolbox.Refused.Withheld(name) =>
        entry(
          group,
          WireProblem.Case("Withheld"),
          text(s"the tool ${name.shown} reads what the run's starter may not read")
        )

  private def maintenance(problem: Maintenance.Refused): WireProblem =
    val (name, message) = problem match
      case Maintenance.Refused.Guarded(_) =>
        (WireProblem.Case("Guarded"), WireProblem.Text("the database contains sources; pass force to replace them"))
      case Maintenance.Refused.UnknownTable(_) =>
        (
          WireProblem.Case("UnknownTable"),
          WireProblem.Text("vacuum accepts only registered tables that exist in the database")
        )
      case Maintenance.Refused.ReindexUnavailable =>
        (WireProblem.Case("ReindexUnavailable"), WireProblem.Text("the source reindex owner is unavailable"))
      case Maintenance.Refused.EmptyTables =>
        (WireProblem.Case("EmptyTables"), WireProblem.Text("vacuum needs at least one registered table"))
      case Maintenance.Refused.Stopped =>
        (WireProblem.Case("Stopped"), WireProblem.Text("the maintenance worker has stopped taking jobs"))
    entry(WireProblem.Group("maintenance"), name, message)

  private def goal(problem: GoalRecordService.Refused): WireProblem = problem match
    case GoalRecordService.Refused.Missing(slug) =>
      entry(WireProblem.Group("goal"), WireProblem.Case("Missing"), text(s"no goal slug '${slug.shown}'"))
    case GoalRecordService.Refused.Orphaned(parent) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("Orphaned"),
        text(s"parentSlug: no goal slug '${parent.shown}'")
      )
    case GoalRecordService.Refused.Unnamed(slug) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("Unnamed"),
        text(
          s"'${slug.shown}' is not a goal slug (lower-case letters, digits, '_', '.' and '-', at most 121 characters)"
        )
      )
    case GoalRecordService.Refused.Taken(slug) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("Taken"),
        text(s"goal slug '${slug.shown}' is another goal's slug or old slug")
      )

  private def goal(problem: GoalControllers.Problem): WireProblem = problem match
    case GoalControllers.Problem.UnknownStatus(word) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("UnknownStatus"),
        text(s"unknown goal status '${word.shown}' (one of: planned, seeding, compiled, reviewed, done)")
      )
    case GoalControllers.Problem.UnknownKind(word) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("UnknownKind"),
        text(s"unknown goal link kind '${word.shown}' (one of: source, article, query, queue-item)")
      )
    case GoalControllers.Problem.Malformed(newtype) =>
      entry(WireProblem.Group("goal"), WireProblem.Case("Malformed"), text(s"not a valid ${newtype.text}"))

  private def goal(problem: GoalService.Refused): WireProblem = problem match
    case GoalService.Refused.Concurrent =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("Concurrent"),
        WireProblem.Text("the goal changed while it was being written; read it again")
      )
    case GoalService.Refused.Taken =>
      entry(WireProblem.Group("goal"), WireProblem.Case("Taken"), WireProblem.Text("the goal slug is taken"))
    case GoalService.Refused.Missing =>
      entry(WireProblem.Group("goal"), WireProblem.Case("Missing"), WireProblem.Text("no such goal"))

  private def backup(problem: Backup.Refused): WireProblem =
    val (name, message) = problem match
      case Backup.Refused.Busy        => (WireProblem.Case("Busy"), WireProblem.Text("a backup is still running"))
      case Backup.Refused.Interrupted =>
        (WireProblem.Case("Interrupted"), WireProblem.Text("the backup was interrupted"))
      case Backup.Refused.InvalidFile =>
        (WireProblem.Case("InvalidFile"), WireProblem.Text("the archive filename is invalid"))
      case Backup.Refused.Missing(_) =>
        (WireProblem.Case("Missing"), WireProblem.Text("the backup archive was not found"))
      case Backup.Refused.InvalidArchive(_) =>
        (WireProblem.Case("InvalidArchive"), WireProblem.Text("the backup archive is invalid"))
    entry(WireProblem.Group("backup"), name, message)

  private def text(raw: String): WireProblem.Text =
    summon[Codec[String, WireProblem.Text, CodecFormat.TextPlain]].decode(raw) match
      case DecodeResult.Value(found) => found
      case _                         => WireProblem.Text("unreadable")

  private def entry(group: WireProblem.Group, problemCase: WireProblem.Case, text: WireProblem.Text): WireProblem =
    WireProblem(group, problemCase, text)

  private def undecodable(input: Undecodable.Input, failure: Undecodable.Failure): WireProblem =
    val problemCase = failure match
      case Undecodable.Failure.Missing         => WireProblem.Case("Missing")
      case Undecodable.Failure.Repeated(_)     => WireProblem.Case("Repeated")
      case Undecodable.Failure.Unknown(_, _)   => WireProblem.Case("Unknown")
      case Undecodable.Failure.Unreadable(_)   => WireProblem.Case("Unreadable")
      case Undecodable.Failure.Unparsable(_)   => WireProblem.Case("Unparsable")
      case Undecodable.Failure.Below(_, _)     => WireProblem.Case("OutOfRange")
      case Undecodable.Failure.Above(_, _)     => WireProblem.Case("OutOfRange")
      case Undecodable.Failure.Malformed(_, _) => WireProblem.Case("Malformed")
      case Undecodable.Failure.Stray(_)        => WireProblem.Case("Unparsable")
      case Undecodable.Failure.Unasked(_)      => WireProblem.Case("UnknownParameter")
    entry(WireProblem.Group("request"), problemCase, Sentence.undecodable(input, failure))

  private def access(problem: Access.Problem): WireProblem =
    val group = WireProblem.Group("access")
    problem match
      case Access.Problem.RefusedNetwork =>
        entry(group, WireProblem.Case("RefusedNetwork"), WireProblem.Text("requests from this network are refused"))
      case Access.Problem.UndeclaredProxy =>
        entry(
          group,
          WireProblem.Case("UndeclaredProxy"),
          WireProblem.Text("the request came through a proxy from a network no proxy-networks setting declares")
        )
      case Access.Problem.MissingHost =>
        entry(group, WireProblem.Case("MissingHost"), WireProblem.Text("the request names no host in a Host header"))
      case Access.Problem.UnknownHost =>
        entry(group, WireProblem.Case("UnknownHost"), WireProblem.Text("the Host header names no host of this server"))
      case Access.Problem.ForeignOrigin =>
        entry(
          group,
          WireProblem.Case("ForeignOrigin"),
          WireProblem.Text("a change from another site's page is refused")
        )
      case Access.Problem.KeyRequired =>
        entry(group, WireProblem.Case("KeyRequired"), WireProblem.Text("this request needs the API key"))
      case Access.Problem.WrongKey =>
        entry(group, WireProblem.Case("WrongKey"), WireProblem.Text("the API key is not this server's"))
      case Access.Problem.StaleSession =>
        entry(
          group,
          WireProblem.Case("StaleSession"),
          WireProblem.Text("the page's session is from before the server restarted: reload the page")
        )
      case Access.Problem.ForgedRequest =>
        entry(
          group,
          WireProblem.Case("ForgedRequest"),
          WireProblem.Text("a change carrying the page's session must carry its token too")
        )

  private def write(problem: Write.Problem): WireProblem =
    val group = WireProblem.Group("settings")
    problem match
      case Write.Problem.NothingToChange =>
        entry(group, WireProblem.Case("NothingToChange"), WireProblem.Text("the request names no setting to change"))
      case Write.Problem.Unknown(_) =>
        entry(group, WireProblem.Case("Unknown"), WireProblem.Text("no setting has this key"))
      case Write.Problem.WrongKind(_, _) =>
        entry(group, WireProblem.Case("WrongKind"), WireProblem.Text("the value is not of its setting's kind"))
      case Write.Problem.OnlyFromEnvironment(_, _) =>
        entry(
          group,
          WireProblem.Case("OnlyFromEnvironment"),
          WireProblem.Text("this credential is read from its environment variable, never from the file")
        )
      case Write.Problem.NotAReference(_) =>
        entry(
          group,
          WireProblem.Case("NotAReference"),
          WireProblem.Text("a credential in the file is a reference: env:NAME, <vault>:<name> or value:<key>")
        )
      case Write.Problem.LiteralWithheld(_) =>
        entry(
          group,
          WireProblem.Case("LiteralWithheld"),
          WireProblem.Text("writing the key itself into the file needs the literal consent")
        )
      case Write.Problem.Changed(_, _) =>
        entry(
          group,
          WireProblem.Case("Changed"),
          WireProblem.Text("the settings file changed since it was read; read it again")
        )
      case Write.Problem.Substituted(_) =>
        entry(
          group,
          WireProblem.Case("Substituted"),
          WireProblem.Text("the setting is written with a substitution or an include; change it in the file by hand")
        )
      case Write.Problem.Included(_, _) =>
        entry(
          group,
          WireProblem.Case("Included"),
          WireProblem.Text("the setting is written in a file the settings file includes; change it there by hand")
        )
      case Write.Problem.NotReadBack(_) =>
        entry(
          group,
          WireProblem.Case("NotReadBack"),
          WireProblem.Text("the edited file does not read back as the change asked")
        )
      case Write.Problem.Administrative(_) =>
        entry(
          group,
          WireProblem.Case("Administrative"),
          WireProblem.Text(
            "this setting runs programs, opens the network or holds a secret: changing it needs settings.admin"
          )
        )

  private def owner(problem: Personal.Problem): WireProblem = problem match
    case Personal.Problem.Anonymous =>
      entry(
        WireProblem.Group("personal"),
        WireProblem.Case("Anonymous"),
        WireProblem.Text("bookmarks, notes and read marks are a person's: an anonymous request has none")
      )
    case Personal.Problem.Automated =>
      entry(
        WireProblem.Group("personal"),
        WireProblem.Case("Automated"),
        WireProblem.Text("bookmarks, notes and read marks are a person's: the server's own work has none")
      )

  private def target(problem: Target.Problem): WireProblem =
    val group = WireProblem.Group("target")
    problem match
      case Target.Problem.MissingKey =>
        entry(group, WireProblem.Case("MissingKey"), WireProblem.Text("an item is marked by its key: id is missing"))
      case Target.Problem.MissingPoint =>
        entry(
          group,
          WireProblem.Case("MissingPoint"),
          WireProblem.Text("a place on the map needs both lat and lon")
        )
      case Target.Problem.MissingPeriod =>
        entry(group, WireProblem.Case("MissingPeriod"), WireProblem.Text("a period needs both from and to"))
      case Target.Problem.EmptyView =>
        entry(
          group,
          WireProblem.Case("EmptyView"),
          WireProblem.Text("a map view needs its state, a place or a period")
        )
      case Target.Problem.NotAnItem =>
        entry(
          group,
          WireProblem.Case("NotAnItem"),
          WireProblem.Text("only an item (a source, an article, …) is read; a view, a point or a period is not")
        )
      case Target.Problem.OutOfRange(_) =>
        entry(group, WireProblem.Case("OutOfRange"), WireProblem.Text("a value of the target is out of its range"))

  private def bookmark(problem: Bookmark.Problem): WireProblem = problem match
    case Bookmark.Problem.Missing(_) =>
      entry(WireProblem.Group("bookmark"), WireProblem.Case("Missing"), WireProblem.Text("no bookmark has this id"))

  private def source(problem: Source.Problem): WireProblem = problem match
    case Source.Problem.Missing(_) =>
      entry(WireProblem.Group("source"), WireProblem.Case("Missing"), WireProblem.Text("no source has this citekey"))
    case Source.Problem.Renamed(_, _) =>
      entry(
        WireProblem.Group("source"),
        WireProblem.Case("Renamed"),
        WireProblem.Text("the citekey is an old one of a renamed source — write to its current citekey instead")
      )

  private def note(problem: NotePublication.Problem): WireProblem = problem match
    case NotePublication.Problem.InvalidBase64(name, _) =>
      entry(
        WireProblem.Group("note"),
        WireProblem.Case("InvalidBase64"),
        text(s"figure '${name.shown}' is not valid base64")
      )
    case NotePublication.Problem.Unusable =>
      entry(
        WireProblem.Group("note"),
        WireProblem.Case("Unusable"),
        WireProblem.Text("the note contains a non-image, empty figure or one larger than limits.asset-bytes")
      )

  private def note(problem: SourceNote.Problem): WireProblem =
    val group = WireProblem.Group("note")
    problem match
      case SourceNote.Problem.Unframed =>
        entry(group, WireProblem.Case("Unframed"), WireProblem.Text("no YAML frontmatter in the note"))
      case SourceNote.Problem.Unnamed =>
        entry(
          group,
          WireProblem.Case("Unnamed"),
          WireProblem.Text("note has no citekey (none in the frontmatter, none supplied)")
        )
      case SourceNote.Problem.Malformed(_) =>
        entry(
          group,
          WireProblem.Case("Malformed"),
          WireProblem.Text("the note names a citekey, a year or a coordinate the library cannot hold")
        )
      case SourceNote.Problem.Unrelated =>
        entry(
          group,
          WireProblem.Case("Unrelated"),
          WireProblem.Text("a relation in the note names no source or a kind of edge the library does not know")
        )
      case SourceNote.Problem.OpenPeriod =>
        entry(
          group,
          WireProblem.Case("OpenPeriod"),
          WireProblem.Text(
            "a period in the note has a start without an end or an end without a start; a source and its findings " +
              "keep only closed periods, so give both years or remove the period"
          )
        )

  private def deleted(problem: Deletion.Problem): WireProblem = problem match
    case Deletion.Problem.Referenced(_, _, _) =>
      entry(
        WireProblem.Group("source"),
        WireProblem.Case("Referenced"),
        WireProblem.Text(
          "the source is referred to by another area's rows — remove those references first (there is no override)"
        )
      )

  private def passages(problem: Passages.Problem): WireProblem =
    val group = WireProblem.Group("passages")
    problem match
      case Passages.Problem.Unasked =>
        entry(group, WireProblem.Case("Unasked"), WireProblem.Text("say what text to find"))
      case Passages.Problem.Malformed(_, _, _) =>
        entry(
          group,
          WireProblem.Case("Malformed"),
          WireProblem.Text("the pattern is not a regular expression the server reads")
        )
      case Passages.Problem.Slow(_, _) =>
        entry(
          group,
          WireProblem.Case("Slow"),
          WireProblem.Text(
            "the pattern ran longer over the source than the setting histmersion.limits.passages.regex-timeout-ms allows"
          )
        )

  private def statement(problem: Statement.Problem): WireProblem =
    val problemCase = problem match
      case Statement.Problem.Empty       => WireProblem.Case("Empty")
      case Statement.Problem.Several(_)  => WireProblem.Case("Several")
      case Statement.Problem.Controls(_) => WireProblem.Case("Controls")
      case Statement.Problem.Failed(_)   => WireProblem.Case("Failed")
      case Statement.Problem.Unrecorded  => WireProblem.Case("Unrecorded")
    entry(WireProblem.Group("query"), problemCase, WireProblem.Text.lift.carried(problem.sentence))

  private def article(problem: Article.Problem): WireProblem = problem match
    case Article.Problem.Missing(_) =>
      entry(WireProblem.Group("article"), WireProblem.Case("Missing"), WireProblem.Text("no article has this slug"))
    case Article.Problem.Stale(_, _) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Stale"),
        WireProblem.Text("the article changed since it was read; read it again")
      )
    case Article.Problem.Untitled =>
      entry(WireProblem.Group("article"), WireProblem.Case("Untitled"), WireProblem.Text("title: an article needs one"))
    case Article.Problem.Unkind(word) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unkind"),
        text(
          s"kind: '${word.shown}' is not an article kind (e.g. " +
            s"${Article.Kind.known.map(Article.Kind.word(_).shown).mkString(", ")})"
        )
      )
    case Article.Problem.InvalidNoteYear =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("InvalidNoteYear"),
        WireProblem.Text("the note's period must use historical years, never zero")
      )
    case Article.Problem.HalfPeriod =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("HalfPeriod"),
        WireProblem.Text("periodStart and periodEnd come together, or neither")
      )
    case Article.Problem.StandIn(_) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("StandIn"),
        WireProblem.Text("summary: a stand-in (placeholder, todo, lorem ipsum…) is no summary; omit it instead")
      )
    case Article.Problem.Unnamed(name) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unnamed"),
        text(s"reasons: '${name.shown}' is not a citekey (e.g. anthony2007)")
      )
    case Article.Problem.Overlong(citekey, length, most) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Overlong"),
        text(s"reasons.${citekey.shown}: coverage rationale ${length.shown} is above ${most.shown}")
      )
    case Article.Problem.UnknownStatus(statuses) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("UnknownStatus"),
        text(s"filter.status: ${statuses.toVector.map(_.shown).mkString(", ")} is no source status")
      )
    case Article.Problem.Inverted(_, _) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Inverted"),
        WireProblem.Text("filter: from comes after to")
      )
    case Article.Problem.Unanchored =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unanchored"),
        WireProblem.Text("filter: further searches need a query, topics or tags to belong to")
      )
    case Article.Problem.Sectionless(section) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Sectionless"),
        text(s"no article section '${section.shown}'")
      )
    case Article.Problem.Unsourced(name) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unsourced"),
        text(s"critiqueReasons: '${name.shown}' names no source")
      )
    case Article.Problem.OverlongCritique(src, dst, length, most) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("OverlongCritique"),
        text(s"critiqueReasons.${src.shown}>${dst.shown}: critique reason ${length.shown} is above ${most.shown}")
      )
    case Article.Problem.Undisputed(one, other) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Undisputed"),
        text(
          s"critiqueReasons: no challenges/refutes/updates/superseded_by edge joins [[${one.shown}]] and " +
            s"[[${other.shown}]] — a reason is for a recorded disagreement (add the edge first)"
        )
      )
    case Article.Problem.Unversioned(slug, id) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unversioned"),
        text(s"no version id '${id.shown}' of article '${slug.shown}'")
      )
    case Article.Problem.Taken(slug) =>
      entry(WireProblem.Group("article"), WireProblem.Case("Taken"), text(s"slug '${slug.shown}' already exists"))
    case Article.Problem.Aliased(slug, other) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Aliased"),
        text(s"slug '${slug.shown}' is an old slug of '${other.shown}', and still names it")
      )

  private def draft(problem: Draft.Problem): WireProblem = problem match
    case Draft.Problem.Undrafted =>
      entry(
        WireProblem.Group("draft"),
        WireProblem.Case("Undrafted"),
        WireProblem.Text("give exactly one of edits, body")
      )
    case Draft.Problem.Overdrafted =>
      entry(
        WireProblem.Group("draft"),
        WireProblem.Case("Overdrafted"),
        WireProblem.Text("give exactly one of edits, body")
      )

  private def ledger(problem: Ledger.Problem): WireProblem = problem match
    case Ledger.Problem.Unreadable(slug) =>
      entry(
        WireProblem.Group("review"),
        WireProblem.Case("Unreadable"),
        text(s"the review ledger of article '${slug.shown}' no longer reads; its history is kept as stored")
      )

  private def filterRecorded(problem: FilterEffect.Refused): WireProblem = problem match
    case FilterEffect.Refused.Recorded(slug) =>
      entry(
        WireProblem.Group("coverage"),
        WireProblem.Case("FilterRecorded"),
        ServerAnswers.text(s"[[${slug.shown}]] records a filter already; the proposal was not applied")
      )

  private def coverage(problem: Coverage.Problem): WireProblem = problem match
    case Coverage.Problem.Unrecorded(_) =>
      entry(
        WireProblem.Group("coverage"),
        WireProblem.Case("Unrecorded"),
        WireProblem.Text(
          "the article records no filter, so it has no generated coverage — set the filter it is compiled from: " +
            "histmersion article patch <slug> --filter-query … (or --filter-topics/--filter-tags), or patch_article " +
            "with `filter`"
        )
      )
    case Coverage.Problem.UnknownStatus(_, _) =>
      entry(
        WireProblem.Group("coverage"),
        WireProblem.Case("UnknownStatus"),
        WireProblem.Text("the article's stored filter names a status no source can have")
      )

  private def research(problem: ArticlesControllers.Problem): WireProblem = problem match
    case ArticlesControllers.Problem.Malformed(_) =>
      entry(
        WireProblem.Group("research"),
        WireProblem.Case("Malformed"),
        WireProblem.Text("the request names a citekey or a slug research cannot hold")
      )

  private def library(problem: LibraryControllers.Problem): WireProblem = problem match
    case LibraryControllers.Problem.Malformed(_) =>
      entry(
        WireProblem.Group("library"),
        WireProblem.Case("Malformed"),
        WireProblem.Text(
          "the request names a value the library cannot hold: a citekey, a year, a coordinate, or a word outside " +
            "its vocabulary (a status, sort, facet field, histogram axis or unit)"
        )
      )
    case LibraryControllers.Problem.HalfPeriod =>
      entry(
        WireProblem.Group("library"),
        WireProblem.Case("HalfPeriod"),
        WireProblem.Text("a period needs both its start and its end, or neither")
      )
    case LibraryControllers.Problem.NotClearable(field) =>
      entry(WireProblem.Group("library"), WireProblem.Case("NotClearable"), notClearable(field))

  private def notClearable(field: LibraryControllers.Problem.Required): WireProblem.Text = field match
    case LibraryControllers.Problem.Required.Title =>
      WireProblem.Text(
        "the json data at body cannot be read — metadata: metadata.title cannot be cleared — null is accepted " +
          "only on year, venue, doi, provenance, calibreId; omit a field to leave it alone"
      )
    case LibraryControllers.Problem.Required.Authors =>
      WireProblem.Text(
        "the json data at body cannot be read — metadata: metadata.authors cannot be cleared — null is accepted " +
          "only on year, venue, doi, provenance, calibreId; omit a field to leave it alone"
      )
    case LibraryControllers.Problem.Required.Status =>
      WireProblem.Text(
        "the json data at body cannot be read — metadata: metadata.status cannot be cleared — null is accepted " +
          "only on year, venue, doi, provenance, calibreId; omit a field to leave it alone"
      )

  private def patched(problem: Patch.Problem): WireProblem =
    val group = WireProblem.Group("source")
    problem match
      case Patch.Problem.Stale(_, _) =>
        entry(
          group,
          WireProblem.Case("Stale"),
          WireProblem.Text("the source changed since the time ifUpdatedAt names; read it again")
        )
      case Patch.Problem.ClearedAndSet(_) =>
        entry(
          group,
          WireProblem.Case("ClearedAndSet"),
          WireProblem.Text("a metadata field is both given and listed in clear")
        )
      case Patch.Problem.SupersededUnlinked(_) =>
        entry(
          group,
          WireProblem.Case("SupersededUnlinked"),
          WireProblem.Text("a superseded source needs a superseded_by edge to the work that supersedes it")
        )
      case Patch.Problem.CalibreNotNumeric(_) =>
        entry(group, WireProblem.Case("CalibreNotNumeric"), WireProblem.Text("a Calibre id is a number"))

  private def renamed(problem: Rename.Problem): WireProblem =
    val group = WireProblem.Group("source")
    problem match
      case Rename.Problem.Same(_) =>
        entry(group, WireProblem.Case("Same"), WireProblem.Text("the source already has this citekey"))
      case Rename.Problem.NotLinkShaped(_) =>
        entry(
          group,
          WireProblem.Case("NotLinkShaped"),
          WireProblem.Text(
            "the new citekey is a valid citekey but not a link-shaped one: a [[link]] to it would resolve to an " +
              "article. Use lower-case letters, digits and '_' with a four-digit year or an underscore " +
              "(e.g. page1959_history)"
          )
        )
      case Rename.Problem.Taken(_) =>
        entry(group, WireProblem.Case("Taken"), WireProblem.Text("another source has the new citekey"))
      case Rename.Problem.Aliased(_, _) =>
        entry(
          group,
          WireProblem.Case("Aliased"),
          WireProblem.Text("the new citekey is a former citekey of another source, and still names it")
        )
      case Rename.Problem.Collides(_, _) =>
        entry(
          group,
          WireProblem.Case("Collides"),
          WireProblem.Text("findings are already stored under the new citekey")
        )

  private def edge(problem: Edge.Problem): WireProblem =
    val group = WireProblem.Group("source")
    problem match
      case Edge.Problem.StoredOn(_, _, _, _) =>
        entry(
          group,
          WireProblem.Case("StoredOn"),
          WireProblem.Text(
            "an edge whose src names another source is stored on that source, not here: patch that source to " +
              "record it"
          )
        )
      case Edge.Problem.ToItself(_) =>
        entry(
          group,
          WireProblem.Case("ToItself"),
          WireProblem.Text("an edge leads from a source to another one: its dst names this source")
        )

  private def note(problem: Note.Problem): WireProblem =
    val group = WireProblem.Group("note")
    problem match
      case Note.Problem.Missing(_) =>
        entry(group, WireProblem.Case("Missing"), WireProblem.Text("no note has this id"))
      case Note.Problem.Changed(_, _) =>
        entry(
          group,
          WireProblem.Case("Changed"),
          WireProblem.Text("the note changed since it was read; read it again")
        )
      case Note.Problem.Unattached(_) =>
        entry(
          group,
          WireProblem.Case("Unattached"),
          WireProblem.Text("a note is written on an item or a place on the map, never on a view or a period")
        )
      case Note.Problem.Blank =>
        entry(group, WireProblem.Case("Blank"), WireProblem.Text("a note needs some text"))
      case Note.Problem.TooLong(_) =>
        entry(
          group,
          WireProblem.Case("TooLong"),
          WireProblem.Text("the note is longer than the setting histmersion.personal.note-length allows")
        )

  private def reading(problem: ReadMark.Problem): WireProblem = problem match
    case ReadMark.Problem.Unreadable(_) =>
      entry(
        WireProblem.Group("reading"),
        WireProblem.Case("Unreadable"),
        WireProblem.Text("only sources and articles are marked read")
      )

  private def seen(problem: Seen.Problem): WireProblem = problem match
    case Seen.Problem.UnknownBoard(asked) =>
      entry(
        WireProblem.Group("seen"),
        WireProblem.Case("UnknownBoard"),
        ServerAnswers.text(
          s"unknown board '${asked.shown}' — one of: ${Seen.Window.values.map(_.board.shown).mkString(", ")}"
        )
      )

  private def period(problem: Period.Problem): WireProblem = problem match
    case Period.Problem.EndsBeforeStart(_, _) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("EndsBeforeStart"),
        WireProblem.Text("the period ends before it starts")
      )

  private def catalogueEvent(problem: Event.Problem): WireProblem = problem match
    case Event.Problem.Missing(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"no event has this id `${id.shown}`")
      )
    case Event.Problem.UnknownStatus(raw, known) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownStatus"),
        ServerAnswers.text(
          s"unknown status value '${raw.shown}' (one of: ${known.map(_.shown).mkString(", ")})"
        )
      )
    case Event.Problem.MalformedYear(raw) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("MalformedYear"),
        ServerAnswers.text(s"${raw.shown} is no historical year")
      )
    case Event.Problem.MalformedGeometry =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("MalformedGeometry"),
        ServerAnswers.text("the event geometry is not readable GeoJSON")
      )
    case Event.Problem.UnknownScale(raw, known) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownScale"),
        ServerAnswers.text(s"unknown event scale '${raw.shown}' (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case Event.Problem.AlreadyExists(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("AlreadyExists"),
        ServerAnswers.text(s"an event already has the id `${id.shown}`")
      )
    case Event.Problem.Aliased(id, current) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("Aliased"),
        ServerAnswers.text(s"`${id.shown}` is an old id of `${current.shown}`")
      )
    case Event.Problem.UnknownPlace(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownPlace"),
        ServerAnswers.text(s"no place has this id `${id.shown}`")
      )
    case Event.Problem.UnknownEvent(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownEvent"),
        ServerAnswers.text(s"no event has this id `${id.shown}` to refer to")
      )
    case Event.Problem.DuplicateDating(citekey) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("DuplicateDating"),
        ServerAnswers.text(s"two datings by `${citekey.shown}`: an event has one dating per source")
      )
    case Event.Problem.DuplicateEdge(src, dst, kind) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("DuplicateEdge"),
        ServerAnswers.text(s"the edge `${src.shown}` ${kind.shown} `${dst.shown}` is given twice")
      )
    case Event.Problem.DuplicateParticipant(actor, role) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("DuplicateParticipant"),
        ServerAnswers.text(s"the participant ${actor.shown} as ${role.shown} is given twice")
      )
    case Event.Problem.MalformedWikidata(raw) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("MalformedWikidata"),
        ServerAnswers.text(s"${raw.shown} is not a Wikidata item id (Q1234; \"\" clears it)")
      )
    case Event.Problem.PartialPoint =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("PartialPoint"),
        ServerAnswers.text("lat and lon go together")
      )
    case Event.Problem.GeometryAndPoint =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("GeometryAndPoint"),
        ServerAnswers.text("give the geometry or a point as lat/lon, not both")
      )
    case Event.Problem.MalformedArea(raw) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("MalformedArea"),
        ServerAnswers.text(s"${raw.shown} is not a box: minLon,minLat,maxLon,maxLat")
      )
    case Event.Problem.UnknownCatalogue(id, known) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownCatalogue"),
        ServerAnswers.text(
          s"no event catalogue is called `${id.shown}` (one of: ${known.map(_.shown).mkString(", ")})"
        )
      )
    case Event.Problem.CatalogueUnavailable(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("CatalogueUnavailable"),
        ServerAnswers.text(
          s"the event catalogue `${id.shown}` cannot be read: no catalogue plugin serves it in this build"
        )
      )

  private def catalogueAttestation(problem: Attestation.Problem): WireProblem = problem match
    case Attestation.Problem.Missing(id) =>
      entry(
        WireProblem.Group("attestation"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"no attestation has this id `${id.shown}`")
      )
    case Attestation.Problem.UnknownTarget(raw, known) =>
      entry(
        WireProblem.Group("attestation"),
        WireProblem.Case("UnknownTarget"),
        ServerAnswers.text(s"unknown attestation target '${raw.shown}' (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case Attestation.Problem.MissingSource(citekey) =>
      entry(
        WireProblem.Group("source"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"no source has this citekey `${citekey.shown}`")
      )

  private def cataloguePlace(problem: Place.Problem): WireProblem = problem match
    case Place.Problem.Missing(id) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"no place has this id `${id.shown}`")
      )
    case Place.Problem.UnknownPick(raw, known) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("UnknownPick"),
        ServerAnswers.text(s"${raw.shown}: unknown geo pick (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case Place.Problem.NotAYear(bound, reason) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("NotAYear"),
        ServerAnswers.text(s"the ${bound.shown} bound is no historical year: ${reason.shown}")
      )
    case Place.Problem.MissingField(field) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("MissingField"),
        ServerAnswers.text(s"missing field: ${field.shown}")
      )
    case Place.Problem.UnknownKind(raw, known) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("UnknownKind"),
        ServerAnswers.text(s"${raw.shown}: unknown kind (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case Place.Problem.MalformedId(raw) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("MalformedId"),
        ServerAnswers.text(
          s"${raw.shown}: not a place id (lowercase letters, digits, '_', '.', '-', starting with a letter or digit)"
        )
      )
    case Place.Problem.PointOutOfRange(lat, lon) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("PointOutOfRange"),
        ServerAnswers.text(
          s"the point (${lat.shown}, ${lon.shown}) is out of range: lat in [-90, 90], lon in [-180, 180]"
        )
      )
    case Place.Problem.InvertedPeriod(start, end) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("InvertedPeriod"),
        ServerAnswers.text(s"the period starts at ${start.shown} but ends at ${end.shown}")
      )
    case Place.Problem.Claimed(id, clash) =>
      val why = clash match
        case Place.Problem.Clash.Taken           => "a place already has it"
        case Place.Problem.Clash.Removed         => "a place was removed under it"
        case Place.Problem.Clash.OldKeyOf(owner) => s"it is an old id of `${owner.shown}`"
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Claimed"),
        ServerAnswers.text(s"the id `${id.shown}` is claimed: $why")
      )
    case Place.Problem.AlreadyExists(id) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("AlreadyExists"),
        ServerAnswers.text(s"a place already has the id `${id.shown}`")
      )
    case Place.Problem.Aliased(id, aliasOf) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Aliased"),
        ServerAnswers.text(s"`${id.shown}` is an old id of `${aliasOf.shown}`")
      )
    case Place.Problem.MissingName(id, label, name, lang, langs) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("MissingName"),
        ServerAnswers.text(
          s"`${label.shown}` (`${id.shown}`) has no name `${name.shown}` (${lang.fold("")(_.shown)})" +
            (if langs.isEmpty then ""
             else s"; it has it in: ${langs.map(_.fold("")(_.shown)).mkString(", ")}")
        )
      )
    case Place.Problem.NameByHand(name, id, label) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("NameByHand"),
        ServerAnswers.text(
          s"`${name.shown}` on `${label.shown}` (`${id.shown}`) came from an import, not from a hand: no hand removes it"
        )
      )
    case Place.Problem.PointOnly(id, label) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("PointOnly"),
        ServerAnswers.text(s"`${label.shown}` (`${id.shown}`) has a shape, and a point override replaces only a point")
      )
    case Place.Problem.Referred(id, label, refs) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Referred"),
        ServerAnswers.text(
          s"`${label.shown}` (`${id.shown}`) is still referred to by " +
            refs.map(r => s"${r.what.shown} (${r.count.shown})").mkString(", ")
        )
      )
    case Place.Problem.NoOverride(id, label) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("NoOverride"),
        ServerAnswers.text(s"`${label.shown}` (`${id.shown}`) has no override set by hand")
      )
    case Place.Problem.Inconsistent(fields) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Inconsistent"),
        ServerAnswers.text(s"inconsistent: ${fields.map(_.shown).mkString(", ")}")
      )
    case Place.Problem.TooLong(field, length, max) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("TooLong"),
        ServerAnswers.text(s"${field.shown} is ${length.shown} characters, at most ${max.shown}")
      )
    case Place.Problem.BadLang(raw) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("BadLang"),
        ServerAnswers.text(s"${raw.shown}: not a language tag (e.g. en, grc, la, pl, sr-latn)")
      )

  private def cataloguePeriod(problem: HistoricalPeriod.Problem): WireProblem = problem match
    case HistoricalPeriod.Problem.Unbounded(id) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("Unbounded"),
        ServerAnswers.text(s"period `${id.shown}` has open bounds that the finite period API cannot represent")
      )
    case HistoricalPeriod.Problem.Missing(id) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"no period has this id `${id.shown}`")
      )
    case HistoricalPeriod.Problem.Orphaned(id, parent) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("Orphaned"),
        ServerAnswers.text(s"period `${id.shown}` names `${parent.shown}` as its parent, but no such period is stored")
      )
    case HistoricalPeriod.Problem.UnknownSource =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("UnknownSource"),
        WireProblem.Text("the period source is unknown (available: periodo)")
      )
    case HistoricalPeriod.Problem.UnreadableJson(detail) =>
      entry(WireProblem.Group("period"), WireProblem.Case("UnreadableJson"), ServerAnswers.text(detail.shown))
    case HistoricalPeriod.Problem.UnknownPreset(region) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("UnknownPreset"),
        ServerAnswers.text(s"unknown timeline preset `${region.shown}`")
      )
    case HistoricalPeriod.Problem.NotAYear(bound, reason) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("NotAYear"),
        ServerAnswers.text(s"the ${bound.shown} search bound is no historical year: ${reason.shown}")
      )
    case HistoricalPeriod.Problem.NoCollection(collections, detail) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("NoCollection"),
        ServerAnswers.text(
          s"no PeriodO collection ${collections.map(_.shown).mkString(", ")} in the dump: ${detail.shown}"
        )
      )

  private def setting(problem: Setting.Problem): WireProblem =
    val group = WireProblem.Group("settings")
    problem match
      case Setting.Problem.Unreadable(_) =>
        entry(group, WireProblem.Case("Unreadable"), WireProblem.Text("the settings file cannot be read"))
      case Setting.Problem.Mistyped(_, _) =>
        entry(
          group,
          WireProblem.Case("Mistyped"),
          WireProblem.Text("an environment variable is not of its setting's kind")
        )
      case Setting.Problem.Malformed(_) =>
        entry(group, WireProblem.Case("Malformed"), WireProblem.Text("a setting's value does not parse"))
      case Setting.Problem.Undeclared(_) =>
        entry(
          group,
          WireProblem.Case("Undeclared"),
          WireProblem.Text("the settings file names a key under histmersion that is no setting")
        )

  private def lint(problem: CheckPlan.Problem): WireProblem =
    val (kind, message) = problem match
      case CheckPlan.Problem.Unknown(asked, known) =>
        (
          WireProblem.Case("Unknown"),
          text(
            s"unknown lint rule(s): ${asked.map(_.shown).mkString(", ")} — known rules: ${known.map(_.shown).mkString(", ")}"
          )
        )
      case CheckPlan.Problem.Unserved(rules) =>
        (
          WireProblem.Case("Unserved"),
          text(s"lint rule(s) registered but not yet served by their owner: ${rules.map(_.shown).mkString(", ")}")
        )
      case CheckPlan.Problem.Unregistered(owner, rule) =>
        (
          WireProblem.Case("Unregistered"),
          text(s"the owner ${owner.shown} serves the lint rule ${rule.shown} without registering it")
        )
      case CheckPlan.Problem.Unanswered(rule) =>
        (WireProblem.Case("Unanswered"), text(s"the owner of the lint rule ${rule.shown} did not report it"))
    entry(WireProblem.Group("lint"), kind, message)

  private def worklist(problem: Worklist.Problem): WireProblem =
    val (kind, text) = problem match
      case Worklist.Problem.BlankText => (WireProblem.Case("BlankText"), WireProblem.Text("queue item text is empty"))
      case Worklist.Problem.MissingDoi(_) =>
        (WireProblem.Case("MissingDoi"), WireProblem.Text("the acquisition item text must name its claimed DOI"))
      case Worklist.Problem.Missing(_) =>
        (WireProblem.Case("Missing"), WireProblem.Text("no acquisition item has this id"))
      case Worklist.Problem.NotOpen(_) =>
        (WireProblem.Case("NotOpen"), WireProblem.Text("the acquisition item is not open"))
      case Worklist.Problem.Unknown(_) =>
        (WireProblem.Case("Unknown"), WireProblem.Text("the request names an unknown state or filter"))
      case Worklist.Problem.Unavailable =>
        (
          WireProblem.Case("Unavailable"),
          WireProblem.Text("acquisition verdicts need the fetch-generation host, which is not connected yet")
        )
      case Worklist.Problem.IncompleteState =>
        (
          WireProblem.Case("IncompleteState"),
          WireProblem.Text(
            "decision, task and paused-run state is unavailable; request kind=acquisition for acquisition state"
          )
        )
    entry(WireProblem.Group("acquire"), kind, text)
