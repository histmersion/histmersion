package com.histmersion
package domain.catalogue.gazetteer

import api.catalogue.gazetteer.{Gazetteer as WireGazetteer, GazetteerOperations}
import api.jobs.{InitPlan, JobDetail, JobInfo}
import api.kernel.problem.Problem as WireProblem
import api.kernel.time.Year as WireYear
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

import java.util.Locale

import scala.caps.SharedCapability
import scala.util.Try

final class GazetteerControllers(
    gazetteer: GazetteerService,
    files: Gazetteer.Files^,
    jobs: JobService,
    runner: CatalogueJobs^,
    limits: GazetteerControllers.Limits,
    contributions: Gazetteer.Contributions^ = Gazetteer.Contributions.empty
) extends SharedCapability:
  import GazetteerControllers.*

  def sources()(using granted: Granted.CatalogueRead): Either[Problems, Vector[WireGazetteer.SourceInfo]] =
    for
      stored <- gazetteer.sources(files)
      registered <- contributions.sources
    yield stored.map(wireSource) ++ registered.map(wireContribution)

  def init(fetch: Option[WireGazetteer.Fetch])(using granted: Granted.CatalogueWrite): Either[Problems, JobInfo] =
    contributions.sources.flatMap { registered =>
      val wanted =
        if fetch.exists(value => value.shown == "true") then
          Gazetteer.Kind.all.map(kind => InitPlan.Fetch.lift.carried(Gazetteer.Kind.wireOf(kind))) ++
            registered.map(source => InitPlan.Fetch.lift.carried(source.key))
        else Vector.empty
      start(
        kind = JobInfo.Kind.Init,
        plan = InitPlan(
          gazetteer = InitPlan.Gazetteer.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = true)),
          periodPresets = InitPlan.Presets.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = true)),
          fetch = wanted,
          check = InitPlan.Check.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = false))
        ),
        about = None
      )(using creator(granted.principal))
    }

  def load(source: WireGazetteer.Source, apply: Option[WireGazetteer.Apply])(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, JobInfo] =
    kindOf(source).flatMap { kind =>
      val name = Gazetteer.Kind.Wire.rawOf(Gazetteer.Kind.wireOf(kind))
      val dry = !apply.exists(value => value.shown == "true")
      start(
        kind = JobInfo.Kind.Init,
        plan = InitPlan(
          gazetteer = InitPlan.Gazetteer.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = false)),
          periodPresets = InitPlan.Presets.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = false)),
          fetch = Vector(InitPlan.Fetch.lift.carried(Gazetteer.Kind.Wire.lifted(name))),
          check = InitPlan.Check.lift.carried(GazetteerService.LoadApply.Applies.lifted(dry))
        ),
        about = None
      )(using creator(granted.principal))
    }

  def fetch(source: WireGazetteer.Source)(using granted: Granted.CatalogueWrite): Either[Problems, JobInfo] =
    contributions.sources.flatMap { registered =>
      val selected = if registered.exists(_.key.shown == source.shown) then Right(source.shown)
      else kindOf(source).map(kind => Gazetteer.Kind.Wire.rawOf(Gazetteer.Kind.wireOf(kind)))
      selected.flatMap { name =>
        start(
          kind = JobInfo.Kind.PlacesFetch,
          plan = InitPlan(
            gazetteer = InitPlan.Gazetteer.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = false)),
            periodPresets = InitPlan.Presets.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = false)),
            fetch = Vector(InitPlan.Fetch.lift.carried(Gazetteer.Kind.Wire.lifted(name))),
            check = InitPlan.Check.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = false))
          ),
          about = Some(s"fetch $name")
        )(using creator(granted.principal))
      }
    }

  private def kindOf(source: WireGazetteer.Source): Either[Problems, Gazetteer.Kind] =
    Gazetteer.Kind
      .parse(Gazetteer.Kind.Wire.lifted(source.shown))
      .toRight(NonEmptyVector.one(unknownSource(source.shown)))

  private def unknownSource(raw: String): GazetteerService.Problem =
    GazetteerService.Problem.UnknownSource(
      unknown = GazetteerService.Problem.Text.lifted(s"'$raw'"),
      available = Gazetteer.Kind.all.map(kind =>
        GazetteerService.Problem.Text.lifted(Gazetteer.Kind.Wire.rawOf(Gazetteer.Kind.wireOf(kind)))
      )
    )

  def imported(
      kind: Option[WireGazetteer.Kind],
      batch: Option[WireGazetteer.Batch],
      dataset: Option[WireGazetteer.Dataset],
      document: GazetteerOperations.Document
  )(using granted: Granted.CatalogueWrite): Either[Problems, WireGazetteer.ImportResult] =
    val defaultKind = kind
      .map(value => value.shown.trim.toLowerCase(Locale.ROOT))
      .filter(k => Place.Kind.known.contains(k))
      .map(k => Place.Kind.lifted(k))
      .getOrElse(Place.Kind.lifted("region"))
    val which = dataset.map(value => value.shown.trim.toLowerCase(Locale.ROOT)) match
      case Some("seed") => GazetteerService.Dataset.Seed
      case _            => GazetteerService.Dataset.Local
    val size = batch
      .map(value => GazetteerService.BatchSize.lifted(value.shown.toInt))
      .filter(raw => GazetteerService.BatchSize.rawOf(raw) > 0)
      .getOrElse(limits.importBatch)
    for
      records <- GazetteerLoader.document(
        text = document.shown,
        defaultKind = defaultKind,
        dataset = Gazetteer.DatasetName.lifted("local"),
        defaultSource = None,
        bareIds = true
      )
      result <- records
        .grouped(GazetteerService.BatchSize.rawOf(size))
        .toVector
        .foldLeft(
          Right(
            Gazetteer.ImportResult(
              places = Gazetteer.Count.lifted(0),
              names = Gazetteer.Count.lifted(0),
              relations = Gazetteer.Count.lifted(0),
              failed = Vector.empty
            )
          ): Either[Problems, Gazetteer.ImportResult]
        ) { (acc, group) =>
          acc
            .flatMap(sum =>
              gazetteer
                .importText(None, which, group)(using creator(granted.principal))
                .map(part => add(sum = sum, part = part))
            )
        }
    yield wireImport(result)

  def rebuild()(using granted: Granted.CatalogueWrite): Either[Problems, WireGazetteer.RebuildResult] =
    gazetteer
      .rebuild(limits.toleranceKm)(using granted)
      .map(wireRebuild)

  def buildHierarchy()(using granted: Granted.CatalogueWrite): Either[Problems, WireGazetteer.HierarchyResult] =
    startJob(
      kind = JobInfo.Kind.PlacesHierarchy,
      plan = None,
      about = Some("build the spatial hierarchy")
    )(using creator(granted.principal)).map(job =>
      WireGazetteer.HierarchyResult(
        edgesCreated = WireGazetteer.Count.lift.carried(Gazetteer.Count.lifted(0L)),
        polygonPlaces = WireGazetteer.Count.lift.carried(Gazetteer.Count.lifted(0L)),
        pointPlaces = WireGazetteer.Count.lift.carried(Gazetteer.Count.lifted(0L)),
        job = WireGazetteer.Job.lift.carried(RawText.lifted(job.id.shown))
      )
    )

  private def start(kind: JobInfo.Kind, plan: InitPlan, about: Option[String])(using
      creator: Creator
  ): Either[Problems, JobInfo] = startJob(kind, Some(plan), about)

  private def startJob(kind: JobInfo.Kind, plan: Option[InitPlan], about: Option[String])(using
      creator: Creator
  ): Either[Problems, JobInfo] =
    val detail = JobDetail(
      about = about.map(value => JobDetail.About.lift.carried(RawText.lifted(value))),
      basemap = None,
      eventImport = None,
      eventRederive = None,
      events = None,
      init = plan,
      mergeApply = None,
      media = None,
      planHash = None,
      recheck = None,
      skippedPeriodCount = JobDetail.SkippedCount.lift.carried(GazetteerService.BatchSize.lifted(0)),
      skippedPeriods = Vector.empty,
      vacuum = None
    )
    for job <- jobs.create(
        kind = Job.Kind.lift.carried(kind),
        creator = creator,
        detail = Some(Job.Detail.lift.carried(RawText.lifted(writeToString(detail)(using detailCodec))))
      )
    yield
      runner.enqueue(job.id)
      info(job)

  private def detailCodec: KindlingsJsonValueCodec[JobDetail] = summon[KindlingsJsonValueCodec[JobDetail]]

object GazetteerControllers:
  private def wireContribution(source: Gazetteer.Contributions.Source): WireGazetteer.SourceInfo =
    WireGazetteer.SourceInfo(
      key = WireGazetteer.Key.lift.carried(source.key),
      kind = WireGazetteer.Kind("plugin"),
      title = WireGazetteer.Title.lift.carried(source.title),
      file = None,
      present = WireGazetteer.Present(literal = true),
      pinnedVersion = None,
      importedVersion = None,
      importedAt = None,
      places = None,
      names = None,
      links = None,
      licence = Some(WireGazetteer.Licence.lift.carried(source.licence)),
      citation = Some(WireGazetteer.Citation.lift.carried(source.citation)),
      periodStart = None,
      periodEnd = None
    )

  final case class Limits(importBatch: GazetteerService.BatchSize, toleranceKm: GazetteerService.ToleranceKm)

  private def creator(principal: Principal): Creator = principal match
    case Principal.Anonymous => Creator.Unattributed(Creator.Surface.Internal)
    case Principal.Person(_) => Creator.Manual(Creator.Part.Unrecorded)
    case Principal.Local     => Creator.Unattributed(Creator.Surface.Rest)

  private def add(sum: Gazetteer.ImportResult, part: Gazetteer.ImportResult): Gazetteer.ImportResult =
    Gazetteer.ImportResult(
      places = Gazetteer.Count.lifted(Gazetteer.Count.rawOf(sum.places) + Gazetteer.Count.rawOf(part.places)),
      names = Gazetteer.Count.lifted(Gazetteer.Count.rawOf(sum.names) + Gazetteer.Count.rawOf(part.names)),
      relations = Gazetteer.Count.lifted(Gazetteer.Count.rawOf(sum.relations) + Gazetteer.Count.rawOf(part.relations)),
      failed = (sum.failed ++ part.failed).distinct.take(20)
    )

  private def info(job: Job): JobInfo =
    JobInfo(
      id = JobInfo.Id.lift.carried(RawText.lifted(job.id.shown)),
      kind = JobInfo.Kind.lift.carried(RawText.lifted(job.kind.shown)),
      status = JobInfo.Status.lift.carried(RawText.lifted(stageWire(job.stage))),
      citekey = None,
      progress = job.progress.map(note => JobInfo.Progress.lift.carried(RawText.lifted(note.shown))),
      problems = job.problems.map(entries =>
        entries.map(entry =>
          WireProblem(
            group = WireProblem.Group.lift.carried(RawText.lifted(entry.group.shown)),
            `case` = WireProblem.Case.lift.carried(RawText.lifted(entry.`case`.shown)),
            text = WireProblem.Text.lift.carried(RawText.lifted(entry.text.shown))
          )
        )
      ),
      sha256 = None,
      createdAt = JobInfo.CreatedAt.lift.carried(RawText.lifted(job.created.shown)),
      updatedAt = JobInfo.UpdatedAt.lift.carried(RawText.lifted(job.updated.shown)),
      acquireItem = None,
      detail = job.detail.flatMap(raw =>
        Try(readFromString[JobDetail](raw.shown)(using summon[KindlingsJsonValueCodec[JobDetail]])).toOption
      )
    )

  private def stageWire(stage: Stage): String = stage match
    case Stage.Queued    => "queued"
    case Stage.Running   => "running"
    case Stage.Paused    => "paused"
    case Stage.Done      => "done"
    case Stage.Failed    => "failed"
    case Stage.Cancelled => "cancelled"

  def wireSource(info: Gazetteer.SourceInfo): WireGazetteer.SourceInfo =
    WireGazetteer.SourceInfo(
      key = WireGazetteer.Key.lift.carried(info.key),
      kind = WireGazetteer.Kind.lift.carried(Gazetteer.Kind.wireOf(info.kind)),
      title = WireGazetteer.Title.lift.carried(info.title),
      file = info.file.map(WireGazetteer.File.lift.carried(_)),
      present = WireGazetteer.Present.lift
        .carried(GazetteerService.LoadApply.Applies.lifted(Gazetteer.SourceInfo.Present.isPresent(info.present))),
      pinnedVersion = info.pinnedVersion.map(value => WireGazetteer.PinnedVersion.lift.carried(value)),
      importedVersion = info.importedVersion.map(value => WireGazetteer.ImportedVersion.lift.carried(value)),
      importedAt = info.importedAt.map(value => WireGazetteer.ImportedAt.lift.carried(value)),
      places = info.places.map(WireGazetteer.Places.lift.carried(_)),
      names = info.names.map(WireGazetteer.Names.lift.carried(_)),
      links = info.links.map(WireGazetteer.Links.lift.carried(_)),
      licence = info.licence.map(WireGazetteer.Licence.lift.carried(_)),
      citation = info.citation.map(WireGazetteer.Citation.lift.carried(_)),
      periodStart = info.periodStart.map(year => WireYear.lift.carried(Place.Geo.RawYear.lift.carried(year))),
      periodEnd = info.periodEnd.map(year => WireYear.lift.carried(Place.Geo.RawYear.lift.carried(year)))
    )

  def wireImport(result: Gazetteer.ImportResult): WireGazetteer.ImportResult =
    WireGazetteer.ImportResult(
      places = WireGazetteer.Count.lift.carried(result.places),
      names = WireGazetteer.Count.lift.carried(result.names),
      relations = WireGazetteer.Count.lift.carried(result.relations),
      failed = result.failed.map(WireGazetteer.Message.lift.carried(_)),
      job = result.job.map(WireGazetteer.Job.lift.carried(_))
    )

  def wireRebuild(result: Gazetteer.RebuildResult): WireGazetteer.RebuildResult =
    WireGazetteer.RebuildResult(
      links = WireGazetteer.Count.lift.carried(result.links),
      byGeometry = WireGazetteer.Count.lift.carried(result.byGeometry),
      byName = WireGazetteer.Count.lift.carried(result.byName),
      located = WireGazetteer.Count.lift.carried(result.located),
      unlocated = WireGazetteer.Count.lift.carried(result.unlocated),
      places = WireGazetteer.Count.lift.carried(result.places)
    )
