package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.api.basemap.Basemap as WireBasemap
import com.histmersion.api.jobs.{JobDetail, JobInfo}
import com.histmersion.api.kernel.problem.Problem as WireProblem
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import sttp.model.StatusCode

import java.nio.ByteBuffer

import scala.util.Try

final class BasemapControllers(
    basemap: BasemapService,
    jobs: JobService,
    runner: BasemapJobs^,
    site: BasemapService.Site
):
  import BasemapControllers.*

  def status(): Either[Problems, WireBasemap.Status] =
    basemap.status(running = runner.running).map(wireStatus)

  def fetch(input: (WireBasemap.LayerWire, WireBasemap.DryRun))(using
      granted: Granted.SettingsWrite
  ): Either[Problems, JobInfo] =
    Basemap.Layer.parseMany(Basemap.Layer.Wires.lifted(input._1.shown)) match
      case Left(problems) => Left(problems)
      case Right(layers)  =>
        if runner.inFlight.isDefined then
          Left(
            NonEmptyVector.one(Basemap.Problem.Busy(Basemap.Text.lifted("a basemap fetch is already running")))
          )
        else
          val plan = WireBasemap.FetchPlan(
            layers = layers.map(layer => WireBasemap.LayerWire.lift.carried(layer.wire)),
            dryRun = input._2
          )
          val detail = JobDetail(
            about = None,
            basemap = Some(JobDetail.Raw.lift.carried(Note.lifted(writeToString(plan)(using planCodec)))),
            eventImport = None,
            eventRederive = None,
            events = None,
            init = None,
            media = None,
            planHash = None,
            recheck = None,
            skippedPeriodCount = JobDetail.SkippedCount(0),
            skippedPeriods = Vector.empty,
            vacuum = None
          )
          for job <- jobs.create(
              kind = Job.Kind.lift.carried(JobInfo.Kind.BasemapFetch),
              creator = creator(granted.principal),
              detail = Some(Job.Detail.lift.carried(Note.lifted(writeToString(detail)(using detailCodec))))
            )
          yield
            runner.enqueue(job.id)
            info(job)

  def remove(layer: WireBasemap.LayerWire)(using
      granted: Granted.SettingsWrite
  ): Either[Problems, WireBasemap.Removed] =
    val _ = granted
    basemap.remove(Basemap.RemoveQuery(layer = Basemap.Layer.Wires.lifted(layer.shown))).map { removed =>
      WireBasemap.Removed(
        removed = removed.removed.map(value => WireBasemap.Removed.Value.lift.carried(value)),
        bytes = WireBasemap.Removed.Bytes.lift.carried(removed.bytes)
      )
    }

  def tile(
      layer: WireBasemap.LayerWire,
      zoom: WireBasemap.Zoom,
      x: WireBasemap.Tile.Column,
      y: WireBasemap.Tile.Row
  ): Either[Problems, BasemapControllers.TileAnswer] =
    basemap
      .tile(
        layer = Basemap.Layer.Wire.lifted(layer.shown),
        zoom = Basemap.Zoom.lift.carried(zoom),
        x = Basemap.Tile.Column.lift.carried(x),
        y = Basemap.Tile.Row.lift.carried(y)
      )
      .map(answer =>
        val cacheControl = WireBasemap.Tile.CacheControl.lift.carried(
          Note.lifted(s"public, max-age=${BasemapService.TileCacheSeconds.rawOf(site.tileCacheSeconds).toString}")
        )
        answer match
          case Basemap.TileAnswer.Found(bytes, mime, gzipEncoded) =>
            (
              bufferOf(bytes),
              WireBasemap.Tile.ContentType.lift.carried(mime),
              Option
                .when(Basemap.TileAnswer.GzipEncoded.rawOf(gzipEncoded))(WireBasemap.Tile.ContentEncoding("gzip")),
              cacheControl,
              StatusCode.Ok
            )
          case Basemap.TileAnswer.Empty(mime) =>
            (
              ByteBuffer.allocate(0),
              WireBasemap.Tile.ContentType.lift.carried(mime),
              None,
              cacheControl,
              StatusCode.NoContent
            )
      )

  private def wireStatus(status: Basemap.Status): WireBasemap.Status =
    WireBasemap.Status(
      available = status.available match
        case Basemap.Status.Available.Available   => WireBasemap.Status.Available.Available
        case Basemap.Status.Available.Unavailable => WireBasemap.Status.Available.Unavailable,
      dir = WireBasemap.Status.Dir.lift.carried(status.dir),
      bbox = WireBasemap.Status.Bbox.lift.carried(status.bbox),
      layers = status.layers.map(wireLayerInfo),
      fetchCommand = WireBasemap.Status.FetchCommand.lift.carried(status.fetchCommand),
      running = status.running.map(running => WireBasemap.Status.Running.lift.carried(running)),
      mapMaxZoom = WireBasemap.Status.MapMaxZoom.lift.carried(status.mapMaxZoom)
    )

  private def wireLayerInfo(info: Basemap.LayerInfo): WireBasemap.LayerInfo =
    WireBasemap.LayerInfo(
      layer = WireBasemap.LayerWire.lift.carried(info.layer),
      present = info.present match
        case Basemap.LayerInfo.Present.Present => WireBasemap.LayerInfo.Present.Present
        case Basemap.LayerInfo.Present.Absent  => WireBasemap.LayerInfo.Present.Absent,
      file = WireBasemap.LayerInfo.File.lift.carried(info.file),
      bytes = WireBasemap.LayerInfo.Bytes.lift.carried(info.bytes),
      minZoom = info.minZoom.map(zoom => WireBasemap.Zoom.lift.carried(zoom)),
      maxZoom = info.maxZoom.map(zoom => WireBasemap.Zoom.lift.carried(zoom)),
      bbox = info.bbox.map(bbox => WireBasemap.LayerInfo.Bbox.lift.carried(bbox)),
      tiles = info.tiles.map(tiles => WireBasemap.LayerInfo.Tiles.lift.carried(tiles)),
      tileType = info.tileType.map(tileType => WireBasemap.LayerInfo.TileType.lift.carried(tileType)),
      attribution = WireBasemap.LayerInfo.Attribution.lift.carried(info.attribution),
      version = info.version.map(version => WireBasemap.LayerInfo.Version.lift.carried(version)),
      error = info.error.map(error => WireBasemap.LayerInfo.Error.lift.carried(error))
    )

object BasemapControllers:
  type TileAnswer =
    (
        ByteBuffer,
        WireBasemap.Tile.ContentType,
        Option[WireBasemap.Tile.ContentEncoding],
        WireBasemap.Tile.CacheControl,
        StatusCode
    )

  private def bufferOf(bytes: Vector[Byte]): ByteBuffer =
    val buffer = ByteBuffer.allocate(bytes.length)
    bytes.foreach { byte =>
      val _ = buffer.put(byte)
    }
    buffer.flip()
    buffer

  private def creator(principal: Principal): Creator = principal match
    case Principal.Anonymous => Creator.Unattributed(Creator.Surface.Internal)
    case Principal.Person(_) => Creator.Manual(Creator.Part.Unrecorded)
    case Principal.Local     => Creator.Unattributed(Creator.Surface.Rest)

  private def info(job: Job): JobInfo =
    JobInfo(
      id = JobInfo.Id.lift.carried(Note.lifted(job.id.shown)),
      kind = JobInfo.Kind.lift.carried(Note.lifted(job.kind.shown)),
      status = JobInfo.Status.lift.carried(Note.lifted(stageWire(job.stage))),
      citekey = None,
      progress = job.progress.map(note => JobInfo.Progress.lift.carried(Note.lifted(note.shown))),
      problems = job.problems.map(entries =>
        entries.map(entry =>
          WireProblem(
            group = WireProblem.Group.lift.carried(Note.lifted(entry.group.shown)),
            `case` = WireProblem.Case.lift.carried(Note.lifted(entry.`case`.shown)),
            text = WireProblem.Text.lift.carried(Note.lifted(entry.text.shown))
          )
        )
      ),
      sha256 = None,
      createdAt = JobInfo.CreatedAt.lift.carried(Note.lifted(job.created.shown)),
      updatedAt = JobInfo.UpdatedAt.lift.carried(Note.lifted(job.updated.shown)),
      acquireItem = None,
      detail = job.detail.flatMap(raw => Try(readFromString[JobDetail](raw.shown)(using detailCodec)).toOption)
    )

  private def stageWire(stage: Stage): String = stage match
    case Stage.Queued    => "queued"
    case Stage.Running   => "running"
    case Stage.Paused    => "paused"
    case Stage.Done      => "done"
    case Stage.Failed    => "failed"
    case Stage.Cancelled => "cancelled"

  private def detailCodec: KindlingsJsonValueCodec[JobDetail] = summon[KindlingsJsonValueCodec[JobDetail]]
  private def planCodec: KindlingsJsonValueCodec[WireBasemap.FetchPlan] =
    summon[KindlingsJsonValueCodec[WireBasemap.FetchPlan]]
