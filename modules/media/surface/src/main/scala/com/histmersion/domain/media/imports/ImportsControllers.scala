package com.histmersion
package domain.media.imports

import api.jobs.JobInfo
import api.kernel.contribution.PluginStanding
import api.media.imports.MediaImport
import domain.kernel.contribution.PluginContribution
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.media.assets.PictureTarget
import util.jobs.Job
import util.nonempty.NonEmptyVector

import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class ImportsControllers(
    providers: ImportProviders^,
    imports: ImportService,
    targets: MediaJobs.Targets^,
    runner: MediaJobRunner^,
    reports: ImportReports,
    limits: ImportsControllers.Limits,
    present: Job -> JobInfo,
    contributions: PluginContribution.Directory
) extends SharedCapability:
  import ImportsControllers.*

  def list: Either[Problems, Vector[MediaImport.ProviderInfo]] =
    for
      registered <- providers.list
      checked <- imports.checkedProviders
    yield ImportProvider.listed(registered, checked).map { listed =>
      val standing = contributions.standing(
        PluginContribution(PluginContribution.Kind.Media, PluginContribution.Id.lift.carried(listed.name))
      ) match
        case PluginContribution.Standing.Installed(plugin) =>
          PluginStanding.Installed(PluginStanding.Plugin.lift.carried(plugin))
        case PluginContribution.Standing.Known(plugin) =>
          PluginStanding.Known(PluginStanding.Plugin.lift.carried(plugin))
        case PluginContribution.Standing.NotInstalled => PluginStanding.NotInstalled
      val count = MediaImport.Checked.lift.carried(listed.checked)
      listed.info.fold(
        MediaImport.ProviderInfo(
          name = MediaImport.Provider.lift.carried(listed.name),
          title = MediaImport.Text.lift.carried(listed.name),
          over = MediaImport.Text("unknown"),
          description =
            MediaImport.Text("no installed plugin serves this collection: its checks and pictures are kept"),
          plugin = MediaImport.Text("not installed"),
          builtin = MediaImport.Flag(literal = false),
          licences = MediaImport.Text("unknown"),
          checked = count,
          standing = standing
        )
      )(info => wireInfo(info, count, standing))
    }

  private def wireInfo(
      info: ImportProvider.Info,
      count: MediaImport.Checked,
      standing: PluginStanding
  ): MediaImport.ProviderInfo =
    info
      .into[MediaImport.ProviderInfo]
      .withFieldConst(_.checked, count)
      .withFieldConst(_.standing, standing)
      .withFieldComputed(_.name, info => MediaImport.Provider.lift.carried(info.provider.name))
      .withFieldComputed(_.title, info => MediaImport.Text.lift.carried(info.title))
      .withFieldComputed(
        _.over,
        info =>
          info.subjects match
            case ImportProvider.Subjects.Places => MediaImport.Text("places")
            case ImportProvider.Subjects.Events => MediaImport.Text("events")
            case ImportProvider.Subjects.Both   => MediaImport.Text("places and events")
      )
      .withFieldComputed(_.description, info => MediaImport.Text.lift.carried(info.description))
      .withFieldComputed(_.plugin, info => MediaImport.Text.lift.carried(info.plugin))
      .withFieldComputed(
        _.builtin,
        info =>
          if info.origin == ImportProvider.Origin.Builtin then MediaImport.Flag(literal = true)
          else MediaImport.Flag(literal = false)
      )
      .withFieldComputed(
        _.licences,
        info =>
          if info.origin == ImportProvider.Origin.Builtin then MediaImport.Text("")
          else MediaImport.Text.lift.carried(info.licences)
      )
      .transform

  private def prepared(input: MediaImport.Request, creator: Creator, mode: Mode): Either[Problems, Prepared] =
    val place = input.place.flatMap(MediaImport.Target.nonblank)
    val event = input.event.flatMap(MediaImport.Target.nonblank)
    val preview = input.dryRun.getOrElse(MediaImport.DryRun(literal = true)) == MediaImport.DryRun(literal = true)
    val target = place
      .map(id => PictureTarget.Place(PictureTarget.Id.lift.carried(id)))
      .orElse(event.map(id => PictureTarget.Event(PictureTarget.Id.lift.carried(id))))
    for
      _ <- if place.nonEmpty && event.nonEmpty then Left(NonEmptyVector.one(Problem.BothTargets)) else Right(())
      _ <- if mode == Mode.Job && preview then Left(NonEmptyVector.one(Problem.DryJob)) else Right(())
      _ <-
        if mode == Mode.Now && !preview && target.isEmpty then Left(NonEmptyVector.one(Problem.BulkApply))
        else Right(())
      provider <- providers.resolve(
        ImportProvider.Name.lift.carried(input.provider.getOrElse(MediaImport.Provider("wikidata")))
      )
      plugin <- Creator.Plugin.lift
        .parsed(provider.info.plugin)
        .left
        .map(_ => NonEmptyVector.one(Problem.InvalidPlugin))
      imported = Creator.Automated(
        Creator.Part.Known(plugin),
        Creator.Part.Known(Creator.Workflow("media-import")),
        Creator.Part.Known(Creator.Agent.Code),
        Creator.Part.Known(Creator.Surface.Internal)
      )
      limit =
        if mode == Mode.Job && input.limit.isEmpty then ImportTarget.Limit.unbounded
        else
          ImportTarget.Limit.bound(
            input.limit.map(ImportTarget.Limit.lift.carried(_)),
            fallback = limits.defaultLimit,
            maximum = limits.maxLimit
          )
      query = ImportTarget.Query(
        provider.info.provider.check,
        provider.selection,
        target,
        limit,
        if input.refresh.contains(MediaImport.Refresh(literal = true)) then ImportTarget.Refresh.Refresh
        else ImportTarget.Refresh.Reuse,
        None
      )
    yield Prepared(
      MediaJobs.Request(
        query,
        limits.batch,
        if preview then CollectionImport.DryRun.Preview else CollectionImport.DryRun.Apply,
        creator = imported,
        requester = creator
      ),
      provider.rule,
      LicencePolicy.of(provider.info.licences)
    )

  def run(input: MediaImport.Request, creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, MediaImport.Report] =
    prepared(input, creator, Mode.Now).flatMap { prepared =>
      runner.exclusive {
        for
          snapshot <- targets.snapshot(prepared.request.query)
          selected <- imports.targets(snapshot.candidates, prepared.request.query)
          report <- providers.part(
            prepared.request.query.provider,
            selected,
            snapshot.context,
            prepared.request.dryRun,
            prepared.request.query.refresh,
            prepared.request.creator
          )
          pending <- imports.targets(snapshot.candidates, all(prepared.request.query))
        yield reports.report(
          prepared.request,
          MediaJobs.Report(Vector(report)),
          prepared.rule,
          prepared.policy,
          snapshot.context,
          pending = MediaImport.Count.of(pending),
          batches = MediaImport.Count(0)
        )
      }
    }

  def start(input: MediaImport.Request, creator: Creator)(using Granted.MediaWrite): Either[Problems, JobInfo] =
    for
      prepared <- prepared(input, creator, Mode.Job)
      _ <- prepared.request.query.target match
        case None    => Right(())
        case Some(_) =>
          targets
            .snapshot(prepared.request.query)
            .flatMap(snapshot => imports.targets(snapshot.candidates, prepared.request.query))
            .map(_ => ())
      started <- runner.start(prepared.request, MediaJobs(imports, providers, targets))
    yield present(started)

object ImportsControllers:
  final case class Limits(defaultLimit: ImportTarget.Limit, maxLimit: ImportTarget.Limit, batch: MediaJobs.Batch)
  final private case class Prepared(request: MediaJobs.Request, rule: MediaImporter.Rule, policy: LicencePolicy)
  private enum Mode derives CanEqual:
    case Now, Job

  enum Problem extends KernelProblem derives CanEqual:
    case BothTargets, DryJob, BulkApply, InvalidPlugin
    def outcome: Outcome = this match
      case BothTargets | DryJob | BulkApply => Outcome.Usage
      case InvalidPlugin                    => Outcome.Fault

  private def all(query: ImportTarget.Query): ImportTarget.Query =
    ImportTarget.Query(
      query.provider,
      query.selection,
      None,
      ImportTarget.Limit.unbounded,
      ImportTarget.Refresh.Reuse,
      None
    )
