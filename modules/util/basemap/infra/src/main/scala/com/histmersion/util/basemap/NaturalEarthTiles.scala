package com.histmersion.util.basemap

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.raster.Mvt
import io.github.iltotore.iron.constraint.any.Pure
import scala.collection.mutable.{ArrayBuffer, TreeMap}
import scala.math.{abs, cos, floor, hypot, log, round, tan, toRadians, Pi}
import scala.util.boundary
import scala.util.boundary.break

object NaturalEarthTiles:
  final case class Limits(tiles: Limits.Tiles, bytes: Limits.Bytes)
  object Limits:
    type Tiles = Tiles.T
    object Tiles extends Newtype[Int, Pure]:
      private[basemap] def rawOf(tiles: Tiles): Int = unwrap(tiles)
    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]:
      private[basemap] def rawOf(bytes: Bytes): Long = unwrap(bytes)

  final case class Tile(id: PmTiles.Entry.TileId, bytes: Vector[Byte])
  final private case class World(x: Double, y: Double)
  final private class Slot:
    val points: ArrayBuffer[Mvt.Feature] = ArrayBuffer.empty[Mvt.Feature]
    val lines: ArrayBuffer[Mvt.Feature] = ArrayBuffer.empty[Mvt.Feature]

  private def problem(damage: Basemap.Text): Basemap.Problem =
    Basemap.Problem.UnreadablePath(at = Basemap.Text("labels"), damage = damage)

  private def world(position: NaturalEarth.Label.Position, zoom: Int): World =
    val extent = Mvt.Extent.int(Mvt.extent).toDouble
    val size = (1L << zoom).toDouble * extent
    val latitude = NaturalEarth.Label.Latitude.rawOf(position.latitude).max(-85.0511287798066).min(85.0511287798066)
    val angle = toRadians(latitude)
    World(
      x = (NaturalEarth.Label.Longitude.rawOf(position.longitude) + 180.0) / 360.0 * size,
      y = (1.0 - log(tan(angle) + 1.0 / cos(angle)) / Pi) / 2.0 * size
    )

  private def simplify(points: Vector[World], tolerance: Double): Vector[World] =
    if points.size <= 2 then points
    else
      val kept = Array.fill(points.size)(false)
      kept(0) = true
      kept(points.size - 1) = true
      var ranges = List(0 -> (points.size - 1))
      while ranges.nonEmpty do
        val (start, end) = ranges.head
        ranges = ranges.tail
        val first = points(start)
        val last = points(end)
        val dx = last.x - first.x
        val dy = last.y - first.y
        val length = hypot(dx, dy)
        var farthest = -1
        var distance = 0.0
        var index = start + 1
        while index < end do
          val point = points(index)
          val away =
            if length == 0.0 then hypot(point.x - first.x, point.y - first.y)
            else abs(dy * point.x - dx * point.y + last.x * first.y - last.y * first.x) / length
          if away > distance then
            distance = away
            farthest = index
          index += 1
        if farthest >= 0 && distance > tolerance then
          kept(farthest) = true
          ranges = (start -> farthest) :: (farthest -> end) :: ranges
      val result = Vector.newBuilder[World]
      points.indices.foreach(index => if kept(index) then result += points(index))
      result.result()

  private def relative(point: World, originX: Double, originY: Double): Either[Basemap.Problem, Mvt.Position] =
    val x = point.x - originX
    val y = point.y - originY
    val invalid = problem(Basemap.Text("a generated vector coordinate is outside the format range"))
    if !x.isFinite || !y.isFinite || x < Int.MinValue.toDouble || x > Int.MaxValue.toDouble ||
      y < Int.MinValue.toDouble || y > Int.MaxValue.toDouble
    then Left(invalid)
    else
      for
        column <- Mvt.X.coordinate(round(x).toInt).left.map(_ => invalid)
        row <- Mvt.Y.coordinate(round(y).toInt).left.map(_ => invalid)
      yield Mvt.Position(column, row)

  private def clip(
      points: Vector[World],
      column: Long,
      row: Long
  ): Either[Basemap.Problem, Vector[Vector[Mvt.Position]]] =
    val extent = Mvt.Extent.int(Mvt.extent).toDouble
    val originX = column.toDouble * extent
    val originY = row.toDouble * extent
    val west = originX - 64.0
    val east = originX + extent + 64.0
    val north = originY - 64.0
    val south = originY + extent + 64.0
    val runs = Vector.newBuilder[Vector[World]]
    var run = Vector.newBuilder[World]
    var open = false
    var index = 0
    while index + 1 < points.size do
      val start = points(index)
      val end = points(index + 1)
      val touches = start.x.max(end.x) >= west && start.x.min(end.x) <= east &&
        start.y.max(end.y) >= north && start.y.min(end.y) <= south
      if touches then
        if !open then
          run = Vector.newBuilder[World]
          run += start
          open = true
        run += end
      else if open then
        runs += run.result()
        open = false
      index += 1
    if open then runs += run.result()
    boundary:
      val result = Vector.newBuilder[Vector[Mvt.Position]]
      runs.result().foreach { points =>
        val positions = Vector.newBuilder[Mvt.Position]
        var previous: Option[Mvt.Position] = None
        var count = 0
        points.foreach { point =>
          relative(point, originX = originX, originY = originY) match
            case Left(damage)                                    => break(Left(damage))
            case Right(position) if !previous.contains(position) =>
              positions += position
              previous = Some(position)
              count += 1
            case Right(_) => ()
        }
        if count >= 2 then result += positions.result()
      }
      Right(result.result())

  private def properties(label: NaturalEarth.Label): Vector[(Mvt.Key, Mvt.Value)] =
    Vector(
      Mvt.Key("kind") -> Mvt.Value.Text(Mvt.Text.lift.carried(label.kind)),
      Mvt.Key("min_zoom") -> Mvt.Value.Integer(Mvt.Number.signed(PmTiles.Zoom.rawOf(label.minimum).toLong))
    ) ++ label.names.map((language, name) =>
      Mvt.Key.lift.carried(language) -> Mvt.Value.Text(Mvt.Text.lift.carried(name))
    ) ++
      label.elevation.map(value => Mvt.Key("elevation") -> Mvt.Value.Integer(Mvt.Number.lift.carried(value)))

  def generate(
      labels: Vector[NaturalEarth.Label],
      maximum: PmTiles.Zoom,
      limits: Limits,
      cancellation: Basemap.Cancellation^
  ): Either[Basemap.Problem, Vector[Tile]] = boundary:
    val ceiling = PmTiles.Zoom.rawOf(maximum)
    if ceiling < 0 || ceiling > 26 then
      break(Left(problem(Basemap.Text("the label zoom is outside the PMTiles range"))))
    val slots = TreeMap.empty[Long, Slot]
    def checked(): Unit =
      if cancellation.state == Basemap.Cancellation.State.Cancelled then
        break(Left(Basemap.Problem.Cancelled(Basemap.Layer.Labels.wire)))
    def slot(zoom: Int, column: Long, row: Long): Slot =
      val id = PmTiles.Entry.TileId.rawOf(
        PmTiles.tileId(
          PmTiles.Zoom.lifted(zoom),
          PmTiles.TileColumn.lifted(column),
          PmTiles.TileRow.lifted(row)
        )
      )
      slots.get(id).getOrElse {
        if slots.size >= Limits.Tiles.rawOf(limits.tiles).max(0) then
          break(Left(problem(Basemap.Text("the generated labels exceed their tile budget"))))
        val created = new Slot
        slots(id) = created
        created
      }
    val extent = Mvt.Extent.int(Mvt.extent).toDouble
    for zoom <- 0 to ceiling do
      checked()
      val side = 1L << zoom
      labels.foreach { label =>
        checked()
        if (zoom == ceiling || PmTiles.Zoom.rawOf(label.minimum) <= zoom + 1) &&
          label.maximum.forall(value => PmTiles.Zoom.rawOf(value) >= zoom + 1)
        then
          val tags = properties(label)
          if label.lines.isEmpty then
            val point = world(label.position, zoom)
            val column = floor(point.x / extent).toLong.max(0L).min(side - 1L)
            val row = floor(point.y / extent).toLong.max(0L).min(side - 1L)
            val position = relative(point, originX = column.toDouble * extent, originY = row.toDouble * extent)
              .fold(damage => break(Left(damage)), identity)
            slot(zoom = zoom, column = column, row = row).points += Mvt.Feature(
              kind = Mvt.Kind.Point,
              geometry = Mvt.point(position),
              properties = tags
            )
          else
            val parts =
              label.lines.map(points => simplify(points.map(world(_, zoom)), extent / 256.0)).filter(_.size >= 2)
            val all = parts.flatten
            if all.nonEmpty then
              val west = floor(all.map(_.x).min / extent).toLong.max(0L)
              val east = floor(all.map(_.x).max / extent).toLong.min(side - 1L)
              val north = floor(all.map(_.y).min / extent).toLong.max(0L)
              val south = floor(all.map(_.y).max / extent).toLong.min(side - 1L)
              for column <- west to east; row <- north to south do
                checked()
                val runs = Vector.newBuilder[Vector[Mvt.Position]]
                parts.foreach { part =>
                  val clipped = clip(part, column = column, row = row).fold(damage => break(Left(damage)), identity)
                  runs ++= clipped
                }
                val found = runs.result()
                if found.nonEmpty then
                  slot(zoom = zoom, column = column, row = row).lines += Mvt.Feature(
                    kind = Mvt.Kind.Line,
                    geometry = Mvt.lines(found),
                    properties = tags
                  )
      }
    var bytes = 0L
    val result = Vector.newBuilder[Tile]
    slots.foreach { (id, slot) =>
      checked()
      val layers = Vector(
        Option.when(slot.points.nonEmpty)(Mvt.Layer(Mvt.Name("physical"), slot.points.toVector)),
        Option.when(slot.lines.nonEmpty)(Mvt.Layer(Mvt.Name("rivers"), slot.lines.toVector))
      ).flatten
      val encoded = PmTiles.gzip(Mvt.tile(layers))
      bytes += encoded.size.toLong
      if bytes > Limits.Bytes.rawOf(limits.bytes).max(0L) then
        break(Left(problem(Basemap.Text("the generated labels exceed their byte budget"))))
      result += Tile(PmTiles.Entry.TileId.lifted(id), encoded)
    }
    Right(result.result())
