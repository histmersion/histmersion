package com.histmersion
package domain.catalogue.gazetteer

import api.catalogue.periods.HistoricalPeriod as WirePeriod
import api.jobs.{InitPlan, JobDetail, SkippedPeriod}
import domain.catalogue.periods.{
  Dataset as PeriodDataset,
  PeriodoDataset,
  PeriodsControllers,
  PeriodService,
  PeriodsSources
}
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Problem as KernelProblem, Problems}
import kernel.boundary.text.Show.shown
import util.database.Writes
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*

import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.util.Locale
import java.util.concurrent.{ConcurrentHashMap, ConcurrentLinkedQueue}
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.GZIPInputStream

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.io.Codec
import scala.io.Source
import scala.util.Try

final class CatalogueJobs(
    jobs: JobService,
    gazetteer: GazetteerService,
    files: Gazetteer.Files^,
    periods: PeriodService,
    periodSources: PeriodsSources,
    bounds: PeriodoDataset.Bounds,
    clock: Clock,
    settings: CatalogueJobs.Settings,
    contributions: Gazetteer.Contributions^ = Gazetteer.Contributions.empty
) extends SharedCapability:
  private val pending = new ConcurrentLinkedQueue[Id[Job]]()
  private val resumed = ConcurrentHashMap.newKeySet[Id[Job]]()
  private val paused = ConcurrentHashMap.newKeySet[Id[Job]]()
  private val requested = new ConcurrentHashMap[Id[Job], Job.Stop]()
  private val lifecycle = ReentrantLock()

  private def locked[A](body: => A): A =
    lifecycle.lock()
    try body
    finally lifecycle.unlock()

  def restored()(using quiet: Writes.Quiet): Either[Problems, Unit] = quiet(pending.clear())

  def control: Job.Control = InitControl()

  def enqueue(job: Id[Job]): Unit =
    pending.add(job)
    ()

  final private class InitControl extends Job.Control:
    def definition: Job.Kinds.Entry = GazetteerJobKinds.Init

    def control(job: Job, action: Job.Control.Action): Either[Problems, Job] =
      locked {
        jobs.find(job.id).flatMap { fresh =>
          def refused(reason: Job.Control.Refusal): Either[Problems, Job] =
            Left(NonEmptyVector.one(Job.Control.Problem.Refused(fresh.id, action, reason)))
          if fresh.kind != definition.kind then refused(Job.Control.Refusal.NotStoppable)
          else if Stage.isTerminal(fresh.stage) then refused(Job.Control.Refusal.Ended)
          else
            (action, fresh.stage) match
              case (Job.Control.Action.Pause, Stage.Running) =>
                if Option(requested.get(fresh.id)).contains(Job.Stop.Cancel) then refused(Job.Control.Refusal.Stopping)
                else
                  val _ = requested.put(fresh.id, Job.Stop.Pause)
                  Right(fresh)
              case (Job.Control.Action.Pause, Stage.Paused)  => refused(Job.Control.Refusal.AlreadyPaused)
              case (Job.Control.Action.Pause, _)             => refused(Job.Control.Refusal.NotStarted)
              case (Job.Control.Action.Resume, Stage.Paused) =>
                if !paused.contains(fresh.id) then refused(Job.Control.Refusal.PausedBeforeRestart)
                else
                  jobs.transition(job = fresh.id, expected = Stage.Paused, to = Stage.Running).map { running =>
                    val _ = paused.remove(fresh.id)
                    val _ = resumed.add(fresh.id)
                    val _ = pending.add(fresh.id)
                    running
                  }
              case (Job.Control.Action.Resume, _)             => refused(Job.Control.Refusal.NotPaused)
              case (Job.Control.Action.Cancel, Stage.Running) =>
                val _ = requested.put(fresh.id, Job.Stop.Cancel)
                Right(fresh)
              case (Job.Control.Action.Cancel, stage) =>
                jobs.stop(job = fresh.id, expected = stage, stop = Job.Stop.Cancel).map { cancelled =>
                  val _ = pending.removeIf(waiting => waiting == fresh.id)
                  val _ = paused.remove(fresh.id)
                  cancelled
                }
        }
      }

  def drain()(using granted: Granted.CatalogueWrite): Unit =
    def loop(): Unit =
      Option(pending.poll()) match
        case None      => ()
        case Some(job) =>
          run(job)
          loop()
    loop()

  private def started(job: Id[Job]): Option[Job] =
    locked {
      if resumed.remove(job) then
        jobs.find(job).toOption.filter(found => Stage.same(one = found.stage, other = Stage.Running))
      else jobs.transition(job = job, expected = Stage.Queued, to = Stage.Running).toOption
    }

  private def run(job: Id[Job])(using Granted.CatalogueWrite): Unit =
    started(job) match
      case None          => ()
      case Some(running) =>
        if running.kind.shown == "places-hierarchy" then runHierarchy(running)
        else
          val plan = running.detail
            .flatMap(raw => Try(readFromString[JobDetail](raw.shown)(using detailCodec)).toOption)
            .flatMap(_.init)
            .getOrElse(CatalogueJobs.emptyPlan)
          runPlan(running, plan)

  private def detailCodec: KindlingsJsonValueCodec[JobDetail] = summon[KindlingsJsonValueCodec[JobDetail]]

  private def runPlan(job: Job, plan: InitPlan)(using Granted.CatalogueWrite): Unit =
    given Creator = job.creator
    val check = plan.check.shown == "true"
    val steps: Vector[(String, () => Either[Problems, String])] =
      (if plan.gazetteer.shown == "true" then Vector("gazetteer" -> (() => seed())) else Vector.empty) ++
        (if plan.periodPresets.shown == "true" then Vector("period presets" -> (() => presets(job)))
         else Vector.empty) ++
        plan.fetch.map(fetch =>
          val name = fetch.shown
          s"${if check then "dry run of" else "fetch"} $name" -> (() => loadSource(name, dry = check))
        )
    @tailrec
    def loop(
        rest: List[(String, () => Either[Problems, String])],
        results: Vector[(String, Either[KernelProblem, String])]
    ): Either[Job.Stop, Vector[(String, Either[KernelProblem, String])]] =
      rest match
        case Nil                  => Right(results)
        case (name, step) :: tail =>
          val _ = jobs.progress(job = job.id, note = Job.Progress.lift.carried(RawText.lifted(name)))
          Option(requested.get(job.id)) match
            case Some(stop) => Left(stop)
            case None       =>
              val outcome =
                try step().left.map(_.head)
                catch
                  case e: Exception =>
                    Left(
                      GazetteerLoader.Problem.Unreadable(
                        where = GazetteerLoader.Problem.Where.lifted(name),
                        damage = GazetteerLoader.Problem.Damage.lifted(e.getClass.getSimpleName)
                      )
                    )
              loop(tail, results :+ (name -> outcome))
    loop(steps.toList, Vector.empty) match
      case Left(stop)     => stopped(job, stop)
      case Right(results) =>
        val failed = results.collect { case (name, Left(problem)) => name -> problem }
        Option(requested.get(job.id)).filter(_ => failed.nonEmpty) match
          case Some(stop) => stopped(job, stop)
          case None       =>
            val _ = requested.remove(job.id)
            concluded(job, results)

  private def stopped(job: Job, stop: Job.Stop): Unit =
    locked {
      val _ = requested.remove(job.id)
      jobs.stop(job = job.id, expected = Stage.Running, stop = stop) match
        case Right(_) if stop == Job.Stop.Pause =>
          val _ = paused.add(job.id)
        case _ => ()
    }

  private def concluded(job: Job, results: Vector[(String, Either[KernelProblem, String])]): Unit =
    val failed = results.collect { case (name, Left(problem)) => name -> problem }
    val done = results.collect { case (name, Right(summary)) => s"$name: $summary" }
    val summary = if done.isEmpty then "nothing to do" else done.mkString("; ")
    if failed.isEmpty then
      val _ = jobs.done(job = job.id, summary = Job.Progress.lift.carried(RawText.lifted(summary)))
    else
      val mapped = failed.map { (name, problem) =>
        val entry = GazetteerAnswers.entryOf(problem)
        Job.Entry(
          group = entry.group,
          `case` = entry.`case`,
          text = Job.Entry.Text.lift.carried(RawText.lifted(s"$name: ${entry.text.shown}"))
        )
      }
      NonEmptyVector
        .from(mapped)
        .foreach(entries =>
          val _ =
            jobs.failed(job = job.id, summary = Job.Progress.lift.carried(RawText.lifted(summary)), problems = entries)
        )

  private def seed()(using Granted.CatalogueWrite)(using Creator): Either[Problems, String] =
    def kindOfDir(name: String): Option[Place.Kind] =
      val singular =
        if name.endsWith("ies") then name.dropRight(3) + "y"
        else if name.endsWith("s") then name.dropRight(1)
        else name
      Option.when(Place.Kind.known.contains(singular))(Place.Kind.lifted(singular))
    files.seedEntries.flatMap { (entries: Vector[Gazetteer.Files.SeedEntry]) =>
      val top: Vector[Gazetteer.Files.SeedEntry] = entries
      val directories: Vector[Gazetteer.Files.SeedEntry] =
        top.filter(entry => Gazetteer.Files.SeedEntry.Directory.rawOf(entry.directory))
      val filesAtTop: Vector[Gazetteer.Files.SeedEntry] = top
        .filter(entry => !Gazetteer.Files.SeedEntry.Directory.rawOf(entry.directory))
        .filter(entry => Gazetteer.Files.Relative.rawOf(entry.relative).contains("/") == false)
        .sortBy(entry => Gazetteer.Files.Relative.rawOf(entry.relative))
      val inDirs: Vector[(Gazetteer.Files.Relative, Option[Place.Kind])] = directories
        .sortBy(entry => Gazetteer.Files.Relative.rawOf(entry.relative))
        .flatMap { (dir: Gazetteer.Files.SeedEntry) =>
          val prefix: String = Gazetteer.Files.Relative.rawOf(dir.relative) + "/"
          entries
            .filter(entry => Gazetteer.Files.Relative.rawOf(entry.relative).startsWith(prefix))
            .filter(entry => !Gazetteer.Files.SeedEntry.Directory.rawOf(entry.directory))
            .sortBy(entry => Gazetteer.Files.Relative.rawOf(entry.relative))
            .map(entry => (entry.relative, kindOfDir(Gazetteer.Files.Relative.rawOf(dir.relative))))
        }
      val planned: Vector[(Gazetteer.Files.Relative, Option[Place.Kind])] =
        filesAtTop.map(entry => (entry.relative, None)) ++ inDirs
      val nonEmpty: Either[Problems, Unit] =
        if planned.isEmpty then
          Left(
            NonEmptyVector.one(
              GazetteerService.Problem.UnreadablePath(
                files.seedWhere,
                GazetteerService.Problem.Text.lifted("no seed files")
              )
            )
          )
        else Right(())
      nonEmpty.flatMap { (_: Unit) =>
        val firstAll: Either[Problems, Vector[Gazetteer.ImportResult]] =
          allOf(
            planned.map((relative: Gazetteer.Files.Relative, kind: Option[Place.Kind]) =>
              importSeedFile(relative, kind)
            )
          )
        firstAll.flatMap { (first: Vector[Gazetteer.ImportResult]) =>
          val retry: Vector[(Gazetteer.Files.Relative, Option[Place.Kind])] = planned
            .zip(first)
            .filter((_, result) => result.failed.nonEmpty)
            .map((plannedEntry, _) => plannedEntry)
          val retryAll: Either[Problems, Vector[Gazetteer.ImportResult]] =
            allOf(
              retry.map((relative: Gazetteer.Files.Relative, kind: Option[Place.Kind]) =>
                importSeedFile(relative, kind)
              )
            )
          retryAll.flatMap { (_: Vector[Gazetteer.ImportResult]) =>
            gazetteer.rebuild(settings.toleranceKm).map { (rebuilt: Gazetteer.RebuildResult) =>
              val places = first.map(result => Gazetteer.Count.rawOf(result.places)).sum
              s"$places place(s) from ${planned.size} file(s); ${Gazetteer.Count.rawOf(rebuilt.links)} finding→place link(s)"
            }
          }
        }
      }
    }

  private def importSeedFile(relative: Gazetteer.Files.Relative, kind: Option[Place.Kind])(using
      Granted.CatalogueWrite
  )(using Creator): Either[Problems, Gazetteer.ImportResult] =
    files.seedBytes(relative).flatMap { (blob: Gazetteer.Files.Blob) =>
      GazetteerLoader
        .document(
          text = textOf(blob.bytes),
          defaultKind = kind.getOrElse(Place.Kind.lifted("region")),
          dataset = Gazetteer.DatasetName.lifted("seed"),
          defaultSource = None,
          bareIds = true
        )
        .flatMap { (records: Vector[Gazetteer.GazRecord]) =>
          val groups: Vector[Vector[Gazetteer.GazRecord]] =
            records.grouped(GazetteerService.BatchSize.rawOf(settings.batch)).toVector
          val start: Either[Problems, Gazetteer.ImportResult] = Right(
            Gazetteer.ImportResult(
              places = Gazetteer.Count.lifted(0),
              names = Gazetteer.Count.lifted(0),
              relations = Gazetteer.Count.lifted(0),
              failed = Vector.empty
            )
          )
          groups.foldLeft(start) { (acc: Either[Problems, Gazetteer.ImportResult], group: Vector[Gazetteer.GazRecord]) =>
            acc.flatMap((sum: Gazetteer.ImportResult) =>
              gazetteer
                .importText(None, GazetteerService.Dataset.Seed, group)
                .map(part =>
                  Gazetteer.ImportResult(
                    places = Gazetteer.Count
                      .lifted(Gazetteer.Count.rawOf(sum.places) + Gazetteer.Count.rawOf(part.places)),
                    names =
                      Gazetteer.Count.lifted(Gazetteer.Count.rawOf(sum.names) + Gazetteer.Count.rawOf(part.names)),
                    relations = Gazetteer.Count
                      .lifted(Gazetteer.Count.rawOf(sum.relations) + Gazetteer.Count.rawOf(part.relations)),
                    failed = (sum.failed ++ part.failed).distinct.take(20)
                  )
                )
            )
          }
        }
    }

  private def presets(job: Job)(using Granted.CatalogueWrite)(using Creator): Either[Problems, String] =
    for
      document <- periodSources.seedDocument()
      dataset <- PeriodoDataset.parse(document, bounds)
      ids = dataset.authorities.flatMap(authority => authority.id +: authority.periods.map(_.id))
      placement <- periods.placement(ids)
      rows = PeriodoDataset.toPeriods(dataset, placement, roots = !PeriodoDataset.curated(dataset))
      written <- periods.write(rows, PeriodDataset.Seed)
      presets <- periods.presetCount
      _ <- dataset.version match
        case Some(version) =>
          periods.setSeedVersion(PeriodService.SeedName("periods"), PeriodService.SeedVersion.lift.carried(version))
        case None => Right(())
      _ <-
        if dataset.skipped.isEmpty then Right(())
        else
          for
            current <- jobs.find(job = job.id)
            detail <- current.detail match
              case Some(raw) =>
                Try(readFromString[JobDetail](raw.shown)(using detailCodec)).toOption.toRight(
                  NonEmptyVector.one(
                    GazetteerService.Problem.UnreadablePath(
                      at = files.manifestAt,
                      damage = GazetteerService.Problem.Text.lifted("the job's detail is not readable")
                    )
                  )
                )
              case None => Right(CatalogueJobs.emptyDetail)
            amended = detail
              .modify(_.skippedPeriods)
              .setTo(
                dataset.skipped
                  .take(PeriodoDataset.skippedListedCount)
                  .map(skipped => jobSkipped(PeriodsControllers.wireSkipped(skipped)))
              )
              .modify(_.skippedPeriodCount)
              .setTo(JobDetail.SkippedCount.lift.carried(GazetteerService.BatchSize.lifted(dataset.skipped.size)))
            _ <- jobs.detail(
              job = job.id,
              detail = Job.Detail.lift.carried(RawText.lifted(writeToString(amended)(using detailCodec)))
            )
          yield ()
    yield
      val skippedNote = if dataset.skipped.isEmpty then "" else s", ${dataset.skipped.size} skipped"
      s"${plural(written.shown.toLong, "period")}, ${plural(presets.shown.toLong, "preset")}$skippedNote"

  private def plural(count: Long, noun: String): String =
    s"$count $noun${if count == 1 then "" else "s"}"

  private def loadSource(name: String, dry: Boolean)(using
      Granted.CatalogueWrite
  )(using Creator): Either[Problems, String] =
    contributions.sources.flatMap { registered =>
      if registered.exists(_.key.shown == name) then
        contributions
          .fetch(
            Gazetteer.SourceInfo.Key.lift.carried(RawText.lifted(name)),
            if dry then GazetteerService.LoadApply.DryRun else GazetteerService.LoadApply.Apply
          )
          .map(result =>
            s"${result.places.shown} places, ${result.names.shown} names, ${result.relations.shown} relations"
          )
      else loadStoredSource(name, dry = dry)
    }

  private def loadStoredSource(name: String, dry: Boolean)(using
      Granted.CatalogueWrite
  )(using Creator): Either[Problems, String] =
    Gazetteer.Kind.parse(Gazetteer.Kind.Wire.lifted(name)) match
      case None =>
        Left(
          NonEmptyVector.one(
            GazetteerService.Problem.UnknownSource(
              unknown = GazetteerService.Problem.Text.lifted(s"'$name'"),
              available = Gazetteer.Kind.all.map(kind =>
                GazetteerService.Problem.Text.lifted(Gazetteer.Kind.Wire.rawOf(Gazetteer.Kind.wireOf(kind)))
              )
            )
          )
        )
      case Some(kind) =>
        if kind == Gazetteer.Kind.Lpf then loadLpf(dry = dry)
        else loadPinned(kind, dry = dry)

  private def loadPinned(kind: Gazetteer.Kind, dry: Boolean)(using
      Granted.CatalogueWrite
  )(using Creator): Either[Problems, String] =
    val source = Gazetteer.sourceKey(kind)
    val wire = Gazetteer.Kind.Wire.rawOf(Gazetteer.Kind.wireOf(kind))
    def missing(pin: Gazetteer.Extract): GazetteerService.Problem =
      GazetteerService.Problem.ExtractMissing(
        source = source,
        version = Gazetteer.LoadCounts.Version.lifted(Gazetteer.Extract.Version.rawOf(pin.version)),
        file = pin.file,
        at = files.extractExpectedWhere(pin.file),
        sha256 = pin.sha256,
        bytes = Gazetteer.Count.lifted(Gazetteer.Extract.Bytes.rawOf(pin.bytes)),
        setting = GazetteerService.Problem.Text.lifted("places.sources.dir"),
        env = GazetteerService.Problem.Text.lifted("HISTMERSION_GAZETTEER_DIR")
      )
    for
      manifest <- files.manifest
      pin <- manifest.extracts
        .find(extract => Gazetteer.Extract.Name.rawOf(extract.name) == wire)
        .toRight(
          NonEmptyVector.one(
            missing(
              Gazetteer.Extract(
                name = Gazetteer.Extract.Name.lifted(wire),
                file = Gazetteer.Extract.File.lifted(s"$wire.ndjson.gz"),
                sha256 = Gazetteer.Extract.Sha256.lifted(""),
                bytes = Gazetteer.Extract.Bytes.lifted(0),
                features = Gazetteer.Extract.Features.lifted(0),
                version = Gazetteer.Extract.Version.lifted(""),
                title = Gazetteer.Extract.Title.lifted(wire),
                licence = Gazetteer.Extract.Licence.lifted(""),
                attribution = None,
                url = None
              )
            )
          )
        )
      blob <- files.extractBytes(pin.file).flatMap {
        case Some(found) => Right(found)
        case None        =>
          pin.url match
            case Some(url) =>
              files
                .fetchExtract(url, pin.file)
                .flatMap(_ =>
                  files.extractBytes(pin.file).flatMap {
                    case Some(found) => Right(found)
                    case None        => Left(NonEmptyVector.one(missing(pin)))
                  }
                )
            case None => Left(NonEmptyVector.one(missing(pin)))
      }
      _ <- Either.cond(
        Gazetteer.Extract.Sha256.rawOf(blob.sha256).equalsIgnoreCase(Gazetteer.Extract.Sha256.rawOf(pin.sha256)),
        (),
        NonEmptyVector.one(
          GazetteerService.Problem.ExtractMissing(
            source = source,
            version = Gazetteer.LoadCounts.Version.lifted(Gazetteer.Extract.Version.rawOf(pin.version)),
            file = pin.file,
            at = files.extractExpectedWhere(pin.file),
            sha256 = pin.sha256,
            bytes = Gazetteer.Count.lifted(Gazetteer.Extract.Bytes.rawOf(pin.bytes)),
            setting = GazetteerService.Problem.Text.lifted("places.sources.dir"),
            env = GazetteerService.Problem.Text.lifted("HISTMERSION_GAZETTEER_DIR")
          )
        )
      )
      text <- Right(gunzipIf(blob.bytes, Gazetteer.Extract.File.rawOf(pin.file)))
      records <- GazetteerLoader.ndjson(
        text = text,
        dataset = Gazetteer.DatasetName.lifted(""),
        defaultKind = Place.Kind.lifted("site"),
        defaultSource = Some(source),
        bareIds = false
      )
      counts <- runBatches(
        source,
        Gazetteer.LoadCounts.Version.lifted(Gazetteer.Extract.Version.rawOf(pin.version)),
        records,
        dry = dry
      )
      _ <-
        if dry then Right(())
        else
          gazetteer.recordSource(
            GazetteerService.StoredSource(
              key = source,
              kind = kind,
              title = Gazetteer.SourceInfo.Title.lifted(Gazetteer.Extract.Title.rawOf(pin.title)),
              version = Gazetteer.SourceInfo.ImportedVersion.lifted(Gazetteer.Extract.Version.rawOf(pin.version)),
              sha256 = blob.sha256,
              file = Gazetteer.SourceInfo.File.lifted(Gazetteer.Extract.File.rawOf(pin.file)),
              url = pin.url,
              licence = Some(Gazetteer.SourceInfo.Licence.lifted(Gazetteer.Extract.Licence.rawOf(pin.licence))),
              citation =
                pin.attribution.map(a => Gazetteer.SourceInfo.Citation.lifted(Gazetteer.Extract.Attribution.rawOf(a))),
              periodStart = None,
              periodEnd = None,
              places =
                Gazetteer.Count.lifted(Gazetteer.Count.rawOf(counts.created) + Gazetteer.Count.rawOf(counts.joined)),
              names = counts.namesAdded,
              links = counts.linksAdded,
              importedAt = Gazetteer.SourceInfo.ImportedAt.lifted(clock.instant().toString)
            )
          )
      _ <-
        if dry then Right(())
        else gazetteer.rebuild(settings.toleranceKm).map(_ => ())
    yield Gazetteer.Description.rawOf(counts.describe)

  private val LpfFile = """(?i).+\.(json|jsonld|geojson|ndjson|jsonl|tsv)(\.gz)?$""".r

  private def loadLpf(dry: Boolean)(using Granted.CatalogueWrite)(using Creator): Either[Problems, String] =
    for
      drops <- files.dropFiles
      dataFiles = drops
        .filter(drop => LpfFile.matches(Gazetteer.Files.Name.rawOf(drop.name)))
        .filter(drop => !Gazetteer.Files.Name.rawOf(drop.name).toLowerCase(Locale.ROOT).endsWith(".meta.json"))
        .sortBy(drop => Gazetteer.Files.Name.rawOf(drop.name))
      _ <- Either.cond(
        dataFiles.nonEmpty,
        (),
        NonEmptyVector.one(
          GazetteerService.Problem
            .UnreadablePath(files.dropWhere, GazetteerService.Problem.Text.lifted("no LPF files in the drop folder"))
        )
      )
      counts <- allOf(dataFiles.map(drop => loadLpfFile(drop, drops, dry = dry)))
    yield counts.map(count => Gazetteer.Description.rawOf(count.describe)).mkString("; ")

  private def loadLpfFile(drop: Gazetteer.Files.DroppedFile, all: Vector[Gazetteer.Files.DroppedFile], dry: Boolean)(
      using Granted.CatalogueWrite
  )(using Creator): Either[Problems, Gazetteer.LoadCounts] =
    val name = Gazetteer.Files.Name.rawOf(drop.name)
    val slug = Gazetteer.datasetSlug(Gazetteer.SourceInfo.File.lifted(name))
    val key = Gazetteer.sourceKey(Gazetteer.Kind.Lpf, Some(slug))
    val version = Gazetteer.LoadCounts.Version.lifted(Gazetteer.Extract.Sha256.rawOf(drop.blob.sha256).take(12))
    val lower = name.toLowerCase(Locale.ROOT)
    val isTsv = lower.endsWith(".tsv") || lower.endsWith(".tsv.gz")
    val isLines = lower.matches(".*\\.(ndjson|jsonl)(\\.gz)?$")
    val text = gunzipIf(drop.blob.bytes, name)
    def sidecar: Option[JsonObject] =
      val base = name.replaceAll("(?i)\\.(jsonld|json|geojson|ndjson|jsonl|tsv)(\\.gz)?$", "")
      all
        .find(other => Gazetteer.Files.Name.rawOf(other.name) == s"$base.meta.json")
        .flatMap(other =>
          Try(
            readFromString[Json](
              gunzipIf(other.blob.bytes, Gazetteer.Files.Name.rawOf(other.name))
            )(using jsonValueCodec)
          ).toOption.flatMap(_.asObject)
        )
    def citationSource(meta: Gazetteer.LpfDataset): Option[Gazetteer.SourceInfo.Key] =
      meta.citation.map(c => Gazetteer.SourceInfo.Key.lifted(Gazetteer.LpfDataset.Citation.rawOf(c)))
    def parseDocument: Either[Problems, (Gazetteer.LpfDataset, Vector[Gazetteer.GazRecord])] =
      if isTsv then
        val meta = GazetteerLoader.dataset(JsonObject.empty, sidecar)
        val lines = text.linesIterator.toVector
        val header = lines.headOption.map(GazetteerLoader.tsvCells).getOrElse(Vector.empty)
        allOf(lines.drop(1).zipWithIndex.toVector.map { (line, n) =>
          GazetteerLoader
            .fromTsvRow(
              header = header,
              cells = GazetteerLoader.tsvCells(line),
              dataset = slug,
              line = n + 2,
              defaultSource = citationSource(meta),
              bareIds = false
            )
            .left
            .map(NonEmptyVector.one(_))
            .map(record => Gazetteer.inDataset(record, meta))
        }).map(records => (meta, records))
      else if isLines then
        val meta = GazetteerLoader.dataset(JsonObject.empty, sidecar)
        GazetteerLoader
          .ndjson(
            text = text,
            dataset = slug,
            defaultKind = Place.Kind.lifted("site"),
            defaultSource = citationSource(meta),
            bareIds = false
          )
          .map(records => (meta, records.map(record => Gazetteer.inDataset(record, meta))))
      else
        Try(readFromString[Json](text)(using jsonValueCodec)).toOption match
          case None =>
            Left(
              NonEmptyVector.one(
                GazetteerLoader.Problem.Unreadable(
                  where = GazetteerLoader.Problem.Where.lifted(name),
                  damage = GazetteerLoader.Problem.Damage.lifted("not a JSON document")
                )
              )
            )
          case Some(doc) =>
            val top = doc.asObject.getOrElse(JsonObject.empty)
            val meta = GazetteerLoader.dataset(top, sidecar)
            val features = doc.asArray
              .orElse(top("features").flatMap(_.asArray))
              .getOrElse(Vector.empty)
            allOf(features.zipWithIndex.toVector.map { (feature, i) =>
              GazetteerLoader
                .fromFeature(
                  j = feature,
                  dataset = slug,
                  ordinal = i,
                  defaultKind = Place.Kind.lifted("site"),
                  defaultSource = citationSource(meta),
                  bareIds = false
                )
                .left
                .map(NonEmptyVector.one(_))
                .map(record => Gazetteer.inDataset(record, meta))
            }).map(records => (meta, records))
    parseDocument.flatMap { (parsed: (Gazetteer.LpfDataset, Vector[Gazetteer.GazRecord])) =>
      val meta: Gazetteer.LpfDataset = parsed._1
      val records: Vector[Gazetteer.GazRecord] = parsed._2
      runBatches(key, version, records, dry = dry).flatMap { (counts: Gazetteer.LoadCounts) =>
        val stored: Either[Problems, Unit] =
          if dry then Right(())
          else
            val span: Place.Period =
              if meta.span.start.isDefined || meta.span.end.isDefined then meta.span
              else
                Place.Period(
                  start = records.flatMap(r => r.span.start).minByOption(Gazetteer.YearLong.rawOf),
                  end = records.flatMap(r => r.span.end).maxByOption(Gazetteer.YearLong.rawOf)
                )
            gazetteer.recordSource(
              GazetteerService.StoredSource(
                key = key,
                kind = Gazetteer.Kind.Lpf,
                title = Gazetteer.SourceInfo.Title.lifted(meta.title.fold(name)(Gazetteer.LpfDataset.Title.rawOf)),
                version = Gazetteer.SourceInfo.ImportedVersion.lifted(Gazetteer.LoadCounts.Version.rawOf(version)),
                sha256 = drop.blob.sha256,
                file = Gazetteer.SourceInfo.File.lifted(name),
                url = None,
                licence =
                  meta.licence.map(l => Gazetteer.SourceInfo.Licence.lifted(Gazetteer.LpfDataset.Licence.rawOf(l))),
                citation =
                  meta.citation.map(c => Gazetteer.SourceInfo.Citation.lifted(Gazetteer.LpfDataset.Citation.rawOf(c))),
                periodStart = span.start,
                periodEnd = span.end,
                places =
                  Gazetteer.Count.lifted(Gazetteer.Count.rawOf(counts.created) + Gazetteer.Count.rawOf(counts.joined)),
                names = counts.namesAdded,
                links = counts.linksAdded,
                importedAt = Gazetteer.SourceInfo.ImportedAt.lifted(clock.instant().toString)
              )
            )
        stored.flatMap { (_: Unit) =>
          val swept: Either[Problems, Unit] =
            if dry then Right(())
            else gazetteer.rebuild(settings.toleranceKm).map(_ => ())
          swept.map(_ => counts)
        }
      }
    }

  private def runBatches(
      source: Gazetteer.SourceKey,
      version: Gazetteer.LoadCounts.Version,
      records: Vector[Gazetteer.GazRecord],
      dry: Boolean
  )(using Granted.CatalogueWrite)(using Creator): Either[Problems, Gazetteer.LoadCounts] =
    val apply = if dry then GazetteerService.LoadApply.DryRun else GazetteerService.LoadApply.Apply
    for
      _ <- gazetteer.beginImport(source, apply)
      batches <- records
        .grouped(GazetteerService.BatchSize.rawOf(settings.batch))
        .toVector
        .foldLeft(Right(Gazetteer.LoadCounts(source, version)): Either[Problems, Gazetteer.LoadCounts]) { (acc, group) =>
          acc.flatMap(total => gazetteer.importBatch(source, version, group, apply).map(count => total + count))
        }
      pruned <- gazetteer.prunePointAreas(
        source,
        settings.pointAreaKinds,
        settings.batch,
        apply
      )
      swept <- gazetteer.sweepImport(source, version, apply)
    yield batches + swept + Gazetteer.LoadCounts(source, version, placesRemoved = pruned)

  private def jobSkipped(skipped: WirePeriod.SkippedPeriod): SkippedPeriod =
    val reason = skipped.reason match
      case WirePeriod.Skip.NoSpan          => "no_span"
      case WirePeriod.Skip.EndsBeforeStart => "ends_before_start"
      case WirePeriod.Skip.OutOfRange      => "out_of_range"
      case WirePeriod.Skip.ImplausibleSpan => "implausible_span"
    SkippedPeriod(
      detail = SkippedPeriod.Detail.lift.carried(skipped.detail),
      id = SkippedPeriod.Id.lift.carried(skipped.id),
      label = SkippedPeriod.Label.lift.carried(skipped.label),
      reason = SkippedPeriod.Reason.lift.carried(RawText.lifted(reason))
    )

  private def allOf[E, A](results: Vector[Either[E, A]]): Either[E, Vector[A]] =
    results.foldLeft(Right(Vector.empty): Either[E, Vector[A]]) { (acc, result) =>
      acc.flatMap(values => result.map(values :+ _))
    }

  private def runHierarchy(job: Job)(using Granted.CatalogueWrite): Unit =
    val outcome = gazetteer.buildHierarchy()
    outcome match
      case Left(problems) =>
        val entries = GazetteerAnswers.entries(problems)
        val _ = jobs.failed(
          job = job.id,
          summary = Job.Progress.lift.carried(RawText.lifted("nothing to do")),
          problems = entries
        )
      case Right(result) =>
        val summary =
          s"${Gazetteer.Count.rawOf(result.edgesCreated)} edges from ${Gazetteer.Count.rawOf(result.polygonPlaces)} polygons × ${Gazetteer.Count.rawOf(result.pointPlaces)} points"
        val _ = jobs.done(job = job.id, summary = Job.Progress.lift.carried(RawText.lifted(summary)))

  private def textOf(bytes: Vector[Byte]): String =
    Source.fromBytes(bytes.toArray)(using Codec.UTF8).mkString

  final private class ByteInput(bytes: Vector[Byte]) extends InputStream:
    private val it = bytes.iterator
    override def read(): Int = if it.hasNext then it.next().toInt & 0xff else -1

  private def gunzipIf(bytes: Vector[Byte], name: String): String =
    if name.toLowerCase(Locale.ROOT).endsWith(".gz") then
      val input = new GZIPInputStream(new ByteInput(bytes))
      try new String(input.readAllBytes(), StandardCharsets.UTF_8)
      finally input.close()
    else textOf(bytes)

object CatalogueJobs:
  final case class Settings(
      batch: GazetteerService.BatchSize,
      toleranceKm: GazetteerService.ToleranceKm,
      pointAreaKinds: Set[Gazetteer.PointAreaKinds]
  )

  private[gazetteer] def emptyDetail: JobDetail = JobDetail(
    about = None,
    basemap = None,
    eventImport = None,
    eventRederive = None,
    events = None,
    init = None,
    media = None,
    planHash = None,
    recheck = None,
    skippedPeriodCount = JobDetail.SkippedCount.lift.carried(GazetteerService.BatchSize.lifted(0)),
    skippedPeriods = Vector.empty,
    vacuum = None
  )

  def emptyPlan: InitPlan = InitPlan(
    gazetteer = InitPlan.Gazetteer.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = false)),
    periodPresets = InitPlan.Presets.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = false)),
    fetch = Vector.empty,
    check = InitPlan.Check.lift.carried(GazetteerService.LoadApply.Applies.lifted(raw = false))
  )
