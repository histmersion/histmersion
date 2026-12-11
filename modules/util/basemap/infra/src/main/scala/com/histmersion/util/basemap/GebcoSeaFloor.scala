package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.raster.{GeoTiff, Png, Raster, Terrarium}
import com.histmersion.util.http.Url
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.Key
import scala.caps.SharedCapability
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import java.util.LinkedHashMap
import scala.math.{atan, floor, sinh, toDegrees, Pi}

object GebcoSeaFloor:
  trait Remote extends SharedCapability:
    def range(url: Url, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]]

  trait Fallback extends SharedCapability:
    def tile(coordinate: SeaFloorTiles.Tile): Either[Problems, Option[Vector[Byte]]]

  private enum FallbackState:
    case Unread
    case Read(image: Option[Raster])

  final case class Part(key: Key, url: Url, grid: GeoTiff.Grid, window: GeoTiff.Window, runs: Vector[GeoTiff.Run])
  final case class Plan(
      region: PmTilesExtract.Region,
      tiles: Vector[SeaFloorTiles.Tile],
      parts: Vector[Part],
      readBytes: PmTiles.ByteCount
  )

  final private case class RowKey(part: Key, row: GeoTiff.Row)

  final private[basemap] class Rows(store: BasemapStore^, root: Key, budget: BasemapService.Etopo.Bytes)
      extends SharedCapability:
    private val gate = ReentrantLock()
    private val cached: LinkedHashMap[RowKey, Vector[Byte]] = LinkedHashMap[RowKey, Vector[Byte]](16, 0.75f, true)
    private val retained = AtomicLong(0L)

    def bytes: PmTiles.ByteCount = PmTiles.ByteCount.lifted(retained.get())

    def at(part: Part, column: GeoTiff.Column, row: GeoTiff.Row): Either[Problems, Option[GeoTiff.Elevation]] =
      if !part.window.contains(column, row) then Right(None)
      else
        gate.lockInterruptibly()
        try
          val key = RowKey(part.key, row)
          val width = Raster.Width.int(part.grid.width).toLong * 2L
          val found = Option(cached.get(key)) match
            case Some(bytes)                                              => Right(bytes)
            case None if width > BasemapService.Etopo.Bytes.rawOf(budget) =>
              Left(invalid(Basemap.Text("a grid row exceeds the row-cache byte budget")))
            case None =>
              part.runs.find(run =>
                GeoTiff.Row.int(row) >= GeoTiff.Row.int(run.firstRow) && GeoTiff.Row.int(row) - GeoTiff.Row.int(
                  run.firstRow
                ) < GeoTiff.Rows.int(run.rows)
              ) match
                case None      => Left(invalid(Basemap.Text("the staged grid has no range for this row")))
                case Some(run) =>
                  val offset = (GeoTiff.Row.int(row) - GeoTiff.Row.int(run.firstRow)).toLong * width
                  store
                    .range(runKey(root, part, run), PmTiles.ByteOffset.lifted(offset), PmTiles.ByteCount.lifted(width))
                    .map { bytes =>
                      while retained
                          .get() + bytes.size.toLong > BasemapService.Etopo.Bytes.rawOf(budget) && !cached.isEmpty
                      do
                        val iterator = cached.entrySet().iterator()
                        val oldest = iterator.next()
                        val _ = retained.addAndGet(-oldest.getValue.size.toLong)
                        iterator.remove()
                      val _ = cached.put(key, bytes)
                      val _ = retained.addAndGet(bytes.size.toLong)
                      bytes
                    }
          found.flatMap { bytes =>
            GeoTiff.Elevation
              .read(
                bytes,
                GeoTiff.Offset.lift.carried(PmTiles.ByteOffset.lifted(GeoTiff.Column.int(column).toLong * 2L))
              )
              .left
              .map(NonEmptyVector.one(_))
              .map(value => Option.unless(part.grid.noData.contains(value))(value))
          }
        finally gate.unlock()

  private def invalid(damage: Basemap.Text): Problems =
    NonEmptyVector.one(Basemap.Problem.UnreadablePath(at = Basemap.Text("GEBCO"), damage = damage))

  private def inside(region: PmTilesExtract.Region, tile: SeaFloorTiles.Tile): Boolean =
    val side = (1L << PmTiles.Zoom.rawOf(tile.zoom)).toDouble
    val column = PmTiles.TileColumn.rawOf(tile.column).toDouble
    val row = PmTiles.TileRow.rawOf(tile.row).toDouble
    def latitude(value: Double): Double = toDegrees(atan(sinh(Pi * (1.0 - 2.0 * value / side))))
    column / side * 360.0 - 180.0 >= PmTiles.Header.E7.rawOf(region.west) &&
    (column + 1.0) / side * 360.0 - 180.0 <= PmTiles.Header.E7.rawOf(region.east) &&
    latitude(row + 1.0) >= PmTiles.Header.E7.rawOf(region.south) && latitude(row) <= PmTiles.Header.E7.rawOf(
      region.north
    )

  private def sampled(
      plan: Plan,
      rows: Rows^,
      tile: SeaFloorTiles.Tile,
      column: Int,
      row: Int
  ): Either[Problems, Option[Terrarium.Elevation]] =
    val size = 256
    val side = (1L << PmTiles.Zoom.rawOf(tile.zoom)).toDouble * size.toDouble
    var sum = 0.0
    var count = 0
    var quarter = 0
    var failure: Option[Problems] = None
    while quarter < 4 && failure.isEmpty do
      val across = if quarter % 2 == 0 then 0.25 else 0.75
      val down = if quarter < 2 then 0.25 else 0.75
      val x = PmTiles.TileColumn.rawOf(tile.column).toDouble * size.toDouble + column.toDouble + across
      val y = PmTiles.TileRow.rawOf(tile.row).toDouble * size.toDouble + row.toDouble + down
      val lon = x / side * 360.0 - 180.0
      val lat = toDegrees(atan(sinh(Pi * (1.0 - 2.0 * y / side))))
      var index = 0
      var found: Option[GeoTiff.Elevation] = None
      while index < plan.parts.size && found.isEmpty && failure.isEmpty do
        val part = plan.parts(index)
        val c = floor((lon - GeoTiff.Degrees.double(part.grid.west)) / GeoTiff.Step.double(part.grid.stepX)).toInt
        val r = floor((GeoTiff.Degrees.double(part.grid.north) - lat) / GeoTiff.Step.double(part.grid.stepY)).toInt
        rows.at(part, GeoTiff.Column.of(c), GeoTiff.Row.of(r)) match
          case Right(value)   => found = value
          case Left(problems) => failure = Some(problems)
        index += 1
      found.foreach { value =>
        sum += GeoTiff.Elevation.short(value).toDouble
        count += 1
      }
      quarter += 1
    failure match
      case Some(problems) => Left(problems)
      case None           => Right(Option.when(count > 0)(Terrarium.Elevation.of((sum / count.toDouble).toFloat)))

  private[basemap] def render(
      plan: Plan,
      rows: Rows^,
      tile: SeaFloorTiles.Tile,
      budget: Raster.Budget,
      fallback: Fallback^,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Raster] =
    val size = 256
    if !Raster.Budget.admits(width = size, height = size, budget = budget) then
      Left(NonEmptyVector.one(Raster.Problem.BudgetExceeded))
    else
      val pixels = Vector.newBuilder[Terrarium.Elevation]
      val edge = !inside(plan.region, tile)
      var alternate: FallbackState = FallbackState.Unread
      var row = 0
      var failure: Option[Problems] = None
      while row < size && failure.isEmpty do
        if cancellation.state == Basemap.Cancellation.State.Cancelled then
          failure = Some(NonEmptyVector.one(Basemap.Problem.Cancelled(Basemap.Layer.Bathymetry.wire)))
        else
          var column = 0
          while column < size && failure.isEmpty do
            sampled(plan, rows, tile, column = column, row = row) match
              case Left(problems)     => failure = Some(problems)
              case Right(Some(value)) => pixels += value
              case Right(None)        =>
                if edge then
                  alternate match
                    case FallbackState.Unread =>
                      alternate = FallbackState.Read(
                        fallback.tile(tile).toOption.flatten.flatMap(bytes => Png.decode(bytes, budget).toOption)
                      )
                    case FallbackState.Read(_) => ()
                  val value = alternate match
                    case FallbackState.Unread            => Terrarium.Elevation.of(0f)
                    case FallbackState.Read(None)        => Terrarium.Elevation.of(0f)
                    case FallbackState.Read(Some(image)) =>
                      val width = Raster.Width.int(image.width)
                      val height = Raster.Height.int(image.height)
                      val sourceRow = (row.toLong * height.toLong / size.toLong).toInt
                      val sourceColumn = (column.toLong * width.toLong / size.toLong).toInt
                      Terrarium.elevation(image.pixels(sourceRow * width + sourceColumn))
                  pixels += value
                else pixels += Terrarium.Elevation.of(0f)
            column += 1
        row += 1
      failure match
        case Some(problems) => Left(problems)
        case None           =>
          Terrarium
            .render(Raster.Width(256), Raster.Height(256), pixels.result(), budget)
            .left
            .map(NonEmptyVector.one(_))

  def build(
      plan: Plan,
      store: BasemapStore^,
      root: Key,
      settings: BasemapService.Gebco,
      budget: Raster.Budget,
      fallback: Fallback^,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Vector[GeneratedArchive.Tile]] =
    val rows = Rows(store, root, settings.cacheBytes)
    val tiles = Vector.newBuilder[GeneratedArchive.Tile]
    val pending = plan.tiles.iterator
    var result: Either[Problems, Unit] = Right(())
    while pending.hasNext && result.isRight do
      val tile = pending.next()
      result = render(plan, rows, tile, budget, fallback, cancellation).flatMap { image =>
        val bytes = Png.encode(image, Png.Compression(6))
        val key = root / Key("tiles") / tile.key
        store.at(key).write(Basemap.Layer.Bathymetry, bytes).map { _ =>
          tiles += GeneratedArchive.Tile.staged(tile.id, key, bytes)
          ()
        }
      }
    result.map(_ => tiles.result())

  def runKey(root: Key, part: Part, run: GeoTiff.Run): Key =
    root / Key("grids") / part.key / Key.lift
      .parsed(
        Basemap.Text.lifted(
          s"${GeoTiff.Offset.long(run.offset)}_${GeoTiff.Length.int(run.length)}.rows"
        )
      )
      .getOrElse(Key.Root)

  def download(
      plan: Plan,
      store: BasemapStore^,
      root: Key,
      remote: Remote^,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Unit] =
    val pending = plan.parts.iterator.flatMap(part => part.runs.iterator.map(part -> _))
    var result: Either[Problems, Unit] = Right(())
    while pending.hasNext && result.isRight do
      val (part, run) = pending.next()
      val key = runKey(root, part, run)
      if cancellation.state == Basemap.Cancellation.State.Cancelled then
        result = Left(NonEmptyVector.one(Basemap.Problem.Cancelled(Basemap.Layer.Bathymetry.wire)))
      else
        result = store.statKey(key).flatMap {
          case Some(stat) if BasemapStore.Bytes.rawOf(stat.bytes) == GeoTiff.Length.int(run.length).toLong => Right(())
          case Some(_) | None                                                                              =>
            remote
              .range(
                part.url,
                PmTiles.ByteOffset.lift.carried(run.offset),
                PmTiles.ByteCount.lifted(GeoTiff.Length.int(run.length).toLong)
              )
              .flatMap { bytes =>
                if bytes.size != GeoTiff.Length.int(run.length) then
                  Left(invalid(Basemap.Text("the grid row range was incomplete")))
                else store.at(key).write(Basemap.Layer.Bathymetry, bytes)
              }
        }
    result

  def plan(
      source: BasemapService.LayerSource,
      settings: BasemapService.Gebco,
      largest: PmTiles.ByteCount,
      remote: Remote^,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Plan] =
    val degrees = BasemapService.Gebco.Degrees.rawOf(settings.degrees)
    val headBytes = PmTiles.ByteCount.rawOf(settings.headers)
    val limit = PmTiles.ByteCount.rawOf(largest)
    if degrees < 1 || degrees > 180 || 180 % degrees != 0 || headBytes < 8L || headBytes > limit || limit > Int.MaxValue.toLong || BasemapService.Gebco.Rows
        .rawOf(settings.rows) < 1 || BasemapService.Gebco.Grids.rawOf(settings.grids) < 1
    then Left(invalid(Basemap.Text("the grid partition or header/row budget is invalid")))
    else
      for
        region <- PmTilesExtract.bounds(source.bbox)
        tiles <- SeaFloorTiles
          .plan(region, source.maximum.getOrElse(PmTiles.Zoom(0)), settings.download.tiles)
          .left
          .map(NonEmptyVector.one(_))
        parts <-
          val selected = for
            west <- -180 until 180 by degrees
            south <- -90 until 90 by degrees
            if west.toDouble < PmTiles.Header.E7.rawOf(region.east) && (west + degrees).toDouble > PmTiles.Header.E7
              .rawOf(region.west) && south.toDouble < PmTiles.Header.E7.rawOf(
              region.north
            ) && (south + degrees).toDouble > PmTiles.Header.E7.rawOf(region.south)
          yield (west, south)
          val out = Vector.newBuilder[Part]
          val pending = selected.iterator
          var result: Either[Problems, Unit] =
            if selected.size > BasemapService.Gebco.Grids.rawOf(settings.grids) then
              Left(invalid(Basemap.Text("the intersecting grids exceed the grid-count budget")))
            else Right(())
          while pending.hasNext && result.isRight do
            val (west, south) = pending.next()
            val url = Url.lift.carried(
              Basemap.Text.lifted(
                Basemap.Text
                  .rawOf(Basemap.Text.lift.carried(settings.url))
                  .replace("{north}", (south + degrees).toDouble.toString)
                  .replace("{south}", south.toDouble.toString)
                  .replace("{west}", west.toDouble.toString)
                  .replace("{east}", (west + degrees).toDouble.toString)
              )
            )
            if cancellation.state == Basemap.Cancellation.State.Cancelled then
              result = Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
            else
              result = remote.range(url, PmTiles.ByteOffset(0L), settings.headers).flatMap { head =>
                val failed = AtomicReference[Option[Problems]](None)
                val reader = new GeoTiff.Reader:
                  def read(offset: GeoTiff.Offset, count: GeoTiff.Length): Either[GeoTiff.Problem, Vector[Byte]] =
                    remote.range(
                      url,
                      PmTiles.ByteOffset.lift.carried(offset),
                      PmTiles.ByteCount.lifted(GeoTiff.Length.int(count).toLong)
                    ) match
                      case Right(bytes)   => Right(bytes)
                      case Left(problems) =>
                        failed.set(Some(problems))
                        Left(GeoTiff.Problem.Incomplete)
                val parsed = GeoTiff.parse(
                  head,
                  reader,
                  GeoTiff.Limits(GeoTiff.Length.of(limit.toInt), GeoTiff.Rows.lift.carried(settings.rows))
                )
                parsed.left.map(problem => failed.get().getOrElse(NonEmptyVector.one(problem))).flatMap { grid =>
                  grid.window(
                    GeoTiff.Degrees.lift.carried(region.west),
                    GeoTiff.Degrees.lift.carried(region.south),
                    GeoTiff.Degrees.lift.carried(region.east),
                    GeoTiff.Degrees.lift.carried(region.north)
                  ) match
                    case None         => Right(())
                    case Some(window) =>
                      grid.runs(window, GeoTiff.Length.of(limit.toInt)).left.map(NonEmptyVector.one(_)).map { runs =>
                        out += Part(
                          Key.lift.parsed(Basemap.Text.lifted(s"${west}_$south")).getOrElse(Key.Root),
                          url,
                          grid,
                          window,
                          runs
                        )
                        ()
                      }
                }
              }
          result.map(_ => out.result())
      yield Plan(
        region,
        tiles,
        parts,
        PmTiles.ByteCount.lifted(parts.iterator.flatMap(_.runs).map(run => GeoTiff.Length.int(run.length).toLong).sum)
      )
