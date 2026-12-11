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
import scala.caps.SharedCapability

final class BasemapControllers(
    basemap: BasemapService,
    jobs: JobService,
    runner: BasemapJobs^,
    site: BasemapService.Site
) extends SharedCapability:
  import BasemapControllers.*

  def status(): Either[Problems, WireBasemap.Status] =
    basemap.status(running = runner.running).map(wireStatus)

  def fetch(input: (WireBasemap.LayerWire, WireBasemap.DryRun))(using
      Granted.SettingsWrite
  ): Either[Problems, JobInfo] =
    fetch(
      WireBasemap.FetchQuery(
        layer = input._1,
        maxZoom = None,
        terrainMaxZoom = None,
        bbox = None,
        dryRun = input._2,
        keepAll = WireBasemap.KeepAll.Trim,
        focus = None
      )
    )

  def fetch(input: WireBasemap.FetchQuery)(using
      granted: Granted.SettingsWrite
  ): Either[Problems, JobInfo] =
    val query = queryOf(input)
    basemap.plan(query) match
      case Left(problems) => Left(problems)
      case Right(layers)  =>
        if runner.inFlight.isDefined then
          Left(
            NonEmptyVector.one(Basemap.Problem.Busy(Basemap.Text.lifted("a basemap fetch is already running")))
          )
        else
          val plan = WireBasemap.FetchPlan(
            layers = layers.map(source => WireBasemap.LayerWire.lift.carried(source.layer.wire)),
            dryRun = input.dryRun,
            query = Some(input)
          )
          val detail = JobDetail(
            about = Some(JobDetail.About.lift.carried(BasemapService.description(query, layers, site))),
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
          for job <- runner.start(
              jobs.create(
                kind = Basemap.jobKind.kind,
                creator = creator(granted.principal),
                detail = Some(Job.Detail.lift.carried(Note.lifted(writeToString(detail)(using detailCodec))))
              )
            )
          yield info(job)

  def remove(layer: WireBasemap.LayerWire)(using Granted.SettingsWrite): Either[Problems, WireBasemap.Removed] =
    remove(WireBasemap.RemoveQuery(layer, None, WireBasemap.Cache.Keep))

  def remove(query: WireBasemap.RemoveQuery)(using
      granted: Granted.SettingsWrite
  ): Either[Problems, WireBasemap.Removed] =
    val _ = granted
    if runner.inFlight.isDefined then
      Left(NonEmptyVector.one(Basemap.Problem.Busy(Basemap.Text.lifted("a basemap fetch is already running"))))
    else
      basemap
        .remove(
          Basemap.RemoveQuery(
            layer = Basemap.Layer.Wires.lifted(query.layer.shown),
            focus = query.focus.map(value => Basemap.Focus.Name.lift.carried(value)),
            cache = if query.cache == WireBasemap.Cache.Clear then Basemap.Cache.Clear else Basemap.Cache.Keep
          )
        )
        .map { removed =>
          WireBasemap.Removed(
            removed = removed.removed.map(value => WireBasemap.Removed.Value.lift.carried(value)),
            bytes = WireBasemap.Removed.Bytes.lift.carried(removed.bytes)
          )
        }

  private[basemap] def tile(
      layer: WireBasemap.LayerWire,
      zoom: WireBasemap.Zoom,
      x: WireBasemap.Tile.Column,
      y: WireBasemap.Tile.Row,
      layers: Option[WireBasemap.Tile.Layers] = None,
      keys: Option[WireBasemap.Tile.Keys] = None
  ): Either[Problems, BasemapControllers.TileAnswer] =
    val result = basemap.tile(
      layer = Basemap.Layer.Wire.lifted(layer.shown),
      zoom = Basemap.Zoom.lift.carried(zoom),
      x = Basemap.Tile.Column.lift.carried(x),
      y = Basemap.Tile.Row.lift.carried(y),
      layers = layers.map(value => Basemap.Tile.Layers.lift.carried(value)),
      keys = keys.map(value => Basemap.Tile.Keys.lift.carried(value))
    )
    result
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
      .left
      .flatMap { problems =>
        problems.head match
          case Basemap.Problem.Offline(_) =>
            val mime = if layer.shown == "vector" then "application/vnd.mapbox-vector-tile"
            else if layer.shown == "bathymetry" then "image/png"
            else "image/webp"
            Right(
              (
                ByteBuffer.allocate(0),
                WireBasemap.Tile.ContentType.lift.carried(Note.lifted(mime)),
                None,
                WireBasemap.Tile.CacheControl("no-store"),
                StatusCode.NoContent
              )
            )
          case _ => Left(problems)
      }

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
      mapMaxZoom = WireBasemap.Status.MapMaxZoom.lift.carried(status.mapMaxZoom),
      freeBytes = WireBasemap.Status.FreeBytes.lift.carried(status.freeBytes),
      hints = status.hints.map(WireBasemap.Status.Hints.lift.carried(_)),
      styles = status.styles.map(style =>
        WireBasemap.StyleState(
          WireBasemap.StyleState.Id.lift.carried(style.id),
          WireBasemap.StyleState.Name.lift.carried(style.name),
          style.missing.map(WireBasemap.LayerInfo.Dropped.lift.carried(_))
        )
      ),
      regions = status.regions.map(region =>
        WireBasemap.Region(
          WireBasemap.FocusName.lift.carried(region.name),
          WireBasemap.Status.Bbox.lift.carried(region.bbox)
        )
      )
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
      error = info.error.map(error => WireBasemap.LayerInfo.Error.lift.carried(error)),
      focus = info.focus.map(value =>
        WireBasemap.Focus(
          WireBasemap.FocusName.lift.carried(value.name),
          WireBasemap.LayerInfo.File.lift.carried(value.file),
          WireBasemap.LayerInfo.Bytes.lift.carried(value.bytes),
          WireBasemap.LayerInfo.Bbox.lift.carried(value.bbox),
          WireBasemap.Zoom.lift.carried(value.minZoom),
          WireBasemap.Zoom.lift.carried(value.maxZoom),
          WireBasemap.LayerInfo.Tiles.lift.carried(value.tiles),
          value.fetchedAt.map(date => WireBasemap.LayerInfo.FetchedAt.lift.carried(date))
        )
      ),
      source = info.source.map(value => WireBasemap.LayerInfo.Source.lift.carried(value)),
      fetchedAt = info.fetchedAt.map(value => WireBasemap.LayerInfo.FetchedAt.lift.carried(value)),
      kept = info.kept.map(value => WireBasemap.LayerInfo.Kept.lift.carried(value)),
      dropped = info.dropped.map(value => WireBasemap.LayerInfo.Dropped.lift.carried(value)),
      onDemand = info.onDemand.map(value =>
        WireBasemap.OnDemand(
          enabled = value.enabled match
            case BasemapService.Demand.Enabled.Enabled  => WireBasemap.OnDemand.Enabled.Enabled
            case BasemapService.Demand.Enabled.Disabled => WireBasemap.OnDemand.Enabled.Disabled,
          maxZoom = WireBasemap.Zoom.lift.carried(value.maxZoom),
          dir = WireBasemap.Status.Dir.lift.carried(value.dir),
          tiles = WireBasemap.LayerInfo.Tiles.lift.carried(value.tiles),
          bytes = WireBasemap.LayerInfo.Bytes.lift.carried(value.bytes),
          maxBytes = WireBasemap.OnDemand.MaxBytes.lift.carried(value.maxBytes),
          offlineUntil = value.offlineUntil.map(until => WireBasemap.OnDemand.OfflineUntil.lift.carried(until))
        )
      )
    )

object BasemapControllers:
  private[basemap] def queryOf(input: WireBasemap.FetchQuery): Basemap.FetchQuery =
    Basemap.FetchQuery(
      layer = Basemap.Layer.Wires.lifted(input.layer.shown),
      dryRun = if input.dryRun == WireBasemap.DryRun.DryRun then Basemap.DryRun.DryRun else Basemap.DryRun.Apply,
      bbox = input.bbox.map(box => Basemap.Status.Bbox.lift.carried(box)),
      maxZoom = input.maxZoom.map(zoom => Basemap.Zoom.lift.carried(zoom)),
      terrainMaxZoom = input.terrainMaxZoom.map(zoom => Basemap.Zoom.lift.carried(zoom)),
      keepAll = if input.keepAll == WireBasemap.KeepAll.KeepAll then Basemap.KeepAll.KeepAll else Basemap.KeepAll.Trim,
      focus = input.focus.map(name => Basemap.Focus.Name.lift.carried(name))
    )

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
