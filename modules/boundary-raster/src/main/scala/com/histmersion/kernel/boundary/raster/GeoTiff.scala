package com.histmersion.kernel.boundary.raster

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability
import scala.math.{ceil, floor}

object GeoTiff:
  type Offset = Offset.T
  object Offset extends Newtype[Long, Pure]:
    private[raster] def of(value: Long): Offset = carry(value)
    def long(value: Offset): Long = unwrap(value)

  type Length = Length.T
  object Length extends Newtype[Int, Pure]:
    private[raster] def of(value: Int): Length = carry(value)
    def int(value: Length): Int = unwrap(value)

  type Rows = Rows.T
  object Rows extends Newtype[Int, Pure]:
    private[raster] def of(value: Int): Rows = carry(value)
    def int(value: Rows): Int = unwrap(value)

  type Row = Row.T
  object Row extends Newtype[Int, Pure]:
    def of(value: Int): Row = carry(value)
    def int(value: Row): Int = unwrap(value)

  type Column = Column.T
  object Column extends Newtype[Int, Pure]:
    def of(value: Int): Column = carry(value)
    def int(value: Column): Int = unwrap(value)

  type Degrees = Degrees.T
  object Degrees extends Newtype[Double, Pure]:
    private[raster] def of(value: Double): Degrees = carry(value)
    def double(value: Degrees): Double = unwrap(value)

  type Step = Step.T
  object Step extends Newtype[Double, Pure]:
    private[raster] def of(value: Double): Step = carry(value)
    def double(value: Step): Double = unwrap(value)

  type Elevation = Elevation.T
  object Elevation extends Newtype[Short, Pure]:
    private[raster] def of(value: Short): Elevation = carry(value)
    def short(value: Elevation): Short = unwrap(value)

    def read(bytes: Vector[Byte], offset: Offset): Either[Problem, Elevation] =
      val at = Offset.long(offset)
      if at < 0L || at > bytes.size.toLong - 2L then Left(Problem.Incomplete)
      else Right(of(((bytes(at.toInt) & 255) | ((bytes(at.toInt + 1) & 255) << 8)).toShort))

  type Tag = Tag.T
  object Tag extends Newtype[Int, Pure]:
    private[raster] def of(value: Int): Tag = carry(value)

  final case class Limits(fieldBytes: Length, rows: Rows)

  trait Reader extends SharedCapability:
    def read(offset: Offset, length: Length): Either[Problem, Vector[Byte]]

  final case class Grid private[raster] (
      west: Degrees,
      north: Degrees,
      stepX: Step,
      stepY: Step,
      width: Raster.Width,
      height: Raster.Height,
      rowOffsets: Vector[Offset],
      noData: Option[Elevation]
  ):
    def window(left: Degrees, bottom: Degrees, right: Degrees, top: Degrees): Option[Window] =
      val coordinates = Vector(left, bottom, right, top).map(Degrees.double)
      if !coordinates.forall(_.isFinite) || Degrees.double(left) > Degrees.double(right) || Degrees.double(
          bottom
        ) > Degrees.double(top)
      then None
      else
        val firstColumn = floor((Degrees.double(left) - Degrees.double(west)) / Step.double(stepX))
          .max(0.0)
          .min(Raster.Width.int(width).toDouble)
          .toInt
        val lastColumn = (ceil((Degrees.double(right) - Degrees.double(west)) / Step.double(stepX)) - 1.0)
          .max(-1.0)
          .min(Raster.Width.int(width).toDouble - 1.0)
          .toInt
        val firstRow = floor((Degrees.double(north) - Degrees.double(top)) / Step.double(stepY))
          .max(0.0)
          .min(Raster.Height.int(height).toDouble)
          .toInt
        val lastRow = (ceil((Degrees.double(north) - Degrees.double(bottom)) / Step.double(stepY)) - 1.0)
          .max(-1.0)
          .min(Raster.Height.int(height).toDouble - 1.0)
          .toInt
        Option.when(firstColumn <= lastColumn && firstRow <= lastRow)(
          new Window(Row.of(firstRow), Row.of(lastRow), Column.of(firstColumn), Column.of(lastColumn))
        )

    def runs(window: Window, largest: Length): Either[Problem, Vector[Run]] =
      val rowBytes = Raster.Width.int(width).toLong * 2L
      val limit = Length.int(largest)
      if Row.int(window.lastRow) >= Raster.Height.int(height) || Column.int(window.lastColumn) >= Raster.Width.int(
          width
        )
      then Left(Problem.Bounds)
      else if rowBytes > limit.toLong || limit <= 0 then Left(Problem.FieldTooLarge)
      else
        val perRun = (limit.toLong / rowBytes).toInt
        val out = Vector.newBuilder[Run]
        var first = Row.int(window.firstRow)
        val last = Row.int(window.lastRow)
        while first <= last do
          var until = first + 1
          while until <= last && until - first < perRun && Offset.long(rowOffsets(until)) == Offset.long(
              rowOffsets(until - 1)
            ) + rowBytes
          do until += 1
          out += Run(
            Row.of(first),
            Rows.of(until - first),
            rowOffsets(first),
            Length.of(((until - first).toLong * rowBytes).toInt)
          )
          first = until
        Right(out.result())

  final case class Window private[raster] (firstRow: Row, lastRow: Row, firstColumn: Column, lastColumn: Column):
    def contains(column: Column, row: Row): Boolean =
      Row.int(row) >= Row.int(firstRow) && Row.int(row) <= Row.int(lastRow) && Column.int(column) >= Column.int(
        firstColumn
      ) && Column.int(column) <= Column.int(lastColumn)

  final case class Run(firstRow: Row, rows: Rows, offset: Offset, length: Length)

  enum Problem extends KernelProblem derives CanEqual:
    case Signature, UnsupportedVariant, Bounds, FieldTooLarge, Incomplete, UnsupportedLayout, MissingStrip,
      InvalidScale, InvalidNoData, DuplicateTag
    case MissingField(tag: Tag)
    case UnsupportedField(tag: Tag)

    def outcome: Outcome = Outcome.Usage

  final private case class Entry(kind: Int, count: Long, offset: Long, inline: Vector[Byte])

  final private case class Directory(entries: Map[Int, Entry]):
    def data(tag: Int, head: Vector[Byte], reader: Reader^, limits: Limits): Either[Problem, Option[Vector[Byte]]] =
      entries.get(tag) match
        case None        => Right(None)
        case Some(entry) =>
          val unit = entry.kind match
            case 1 | 2 | 6 | 7 => 1
            case 3 | 8         => 2
            case 4 | 9 | 11    => 4
            case 5 | 10 | 12   => 8
            case _             => 0
          val size = entry.count * unit.toLong
          if unit == 0 then Left(Problem.UnsupportedField(Tag.of(tag)))
          else if size > Length.int(limits.fieldBytes).toLong || size > Int.MaxValue.toLong then
            Left(Problem.FieldTooLarge)
          else if size <= 4L then Right(Some(entry.inline.take(size.toInt)))
          else readAt(head, reader, offset = entry.offset, length = size.toInt, limits = limits).map(Some(_))

    def integers(tag: Int, head: Vector[Byte], reader: Reader^, limits: Limits): Either[Problem, Option[Vector[Long]]] =
      data(tag, head, reader, limits).flatMap {
        case None        => Right(None)
        case Some(bytes) =>
          entries.get(tag) match
            case Some(entry) if entry.kind == 3 || entry.kind == 4 =>
              val unit = if entry.kind == 3 then 2 else 4
              Right(Some(Vector.tabulate(entry.count.toInt)(i => little(bytes, at = i * unit, size = unit))))
            case Some(_) | None => Left(Problem.UnsupportedField(Tag.of(tag)))
      }

    def one(
        tag: Int,
        fallback: Option[Long],
        head: Vector[Byte],
        reader: Reader^,
        limits: Limits
    ): Either[Problem, Long] =
      integers(tag, head, reader, limits).flatMap { values =>
        values.flatMap(_.headOption).orElse(fallback).toRight(Problem.MissingField(Tag.of(tag)))
      }

    def doubles(tag: Int, head: Vector[Byte], reader: Reader^, limits: Limits): Either[Problem, Vector[Double]] =
      data(tag, head, reader, limits).flatMap {
        case None        => Left(Problem.MissingField(Tag.of(tag)))
        case Some(bytes) =>
          entries.get(tag) match
            case Some(entry) if entry.kind == 12 =>
              Right(
                Vector.tabulate(entry.count.toInt)(i =>
                  java.lang.Double.longBitsToDouble(little(bytes, at = i * 8, size = 8))
                )
              )
            case Some(_) | None => Left(Problem.UnsupportedField(Tag.of(tag)))
      }

    def noData(head: Vector[Byte], reader: Reader^, limits: Limits): Either[Problem, Option[Elevation]] =
      data(42113, head, reader, limits).flatMap {
        case None        => Right(None)
        case Some(bytes) =>
          if !entries.get(42113).exists(_.kind == 2) then Left(Problem.UnsupportedField(Tag.of(42113)))
          else
            bytes
              .takeWhile(_ != 0)
              .map(byte => (byte & 255).toChar)
              .mkString
              .trim
              .toDoubleOption
              .filter(value => value.isFinite && value >= Short.MinValue.toDouble && value <= Short.MaxValue.toDouble)
              .map(value => Some(Elevation.of(value.toShort)))
              .toRight(Problem.InvalidNoData)
      }

  private def readAt(
      head: Vector[Byte],
      reader: Reader^,
      offset: Long,
      length: Int,
      limits: Limits
  ): Either[Problem, Vector[Byte]] =
    if offset < 0L || length < 0 || offset > Long.MaxValue - length.toLong then Left(Problem.Bounds)
    else if length > Length.int(limits.fieldBytes) then Left(Problem.FieldTooLarge)
    else if offset + length.toLong <= head.size.toLong then Right(head.slice(offset.toInt, offset.toInt + length))
    else
      reader.read(Offset.of(offset), Length.of(length)).flatMap { bytes =>
        Either.cond(bytes.size == length, bytes, Problem.Incomplete)
      }

  private def little(bytes: Vector[Byte], at: Int, size: Int): Long =
    var value = 0L
    var index = 0
    while index < size do
      value |= (bytes(at + index).toLong & 255L) << (index * 8)
      index += 1
    value

  def parse(head: Vector[Byte], reader: Reader^, limits: Limits): Either[Problem, Grid] =
    if head.size < 8 || head(0) != 73 || head(1) != 73 then Left(Problem.Signature)
    else if little(head, at = 2, size = 2) != 42L then Left(Problem.UnsupportedVariant)
    else
      val offset = little(head, at = 4, size = 4)
      for
        count <- readAt(head, reader, offset = offset, length = 2, limits = limits)
        size = little(count, at = 0, size = 2).toInt
        bytes <- readAt(head, reader, offset = offset + 2L, length = size * 12, limits = limits)
        records = Vector.tabulate(size) { index =>
          val at = index * 12
          little(bytes, at = at, size = 2).toInt -> Entry(
            kind = little(bytes, at = at + 2, size = 2).toInt,
            count = little(bytes, at = at + 4, size = 4),
            offset = little(bytes, at = at + 8, size = 4),
            inline = bytes.slice(at + 8, at + 12)
          )
        }
        entries = records.toMap
        _ <- Either.cond(entries.size == records.size, (), Problem.DuplicateTag)
        grid <- gridOf(Directory(entries), head, reader, limits)
      yield grid

  private def gridOf(directory: Directory, head: Vector[Byte], reader: Reader^, limits: Limits): Either[Problem, Grid] =
    for
      width <- directory.one(256, None, head, reader, limits)
      height <- directory.one(257, None, head, reader, limits)
      bits <- directory.one(258, None, head, reader, limits)
      compression <- directory.one(259, Some(1L), head, reader, limits)
      bands <- directory.one(277, Some(1L), head, reader, limits)
      planar <- directory.one(284, Some(1L), head, reader, limits)
      sample <- directory.one(339, Some(1L), head, reader, limits)
      _ <- Either.cond(
        bits == 16L && compression == 1L && bands == 1L && planar == 1L && sample == 2L &&
          !directory.entries.contains(322),
        (),
        Problem.UnsupportedLayout
      )
      _ <- Either.cond(
        width > 0L && width <= Int.MaxValue.toLong / 2L && height > 0L && height <= Rows.int(limits.rows).toLong,
        (),
        Problem.Bounds
      )
      perStrip <- directory.one(278, Some(height), head, reader, limits)
      _ <- Either.cond(perStrip > 0L, (), Problem.Bounds)
      strips <- directory.integers(273, head, reader, limits).flatMap(_.toRight(Problem.MissingField(Tag.of(273))))
      scale <- directory.doubles(33550, head, reader, limits)
      tie <- directory.doubles(33922, head, reader, limits)
      _ <- Either.cond(
        scale.size >= 2 && tie.size >= 6 && scale.take(2).forall(value => value.isFinite && value > 0.0) && tie.forall(
          _.isFinite
        ),
        (),
        Problem.InvalidScale
      )
      keys <- directory.integers(34735, head, reader, limits)
      noData <- directory.noData(head, reader, limits)
      offsets <- rows(strips, perStrip = perStrip, height = height, width = width)
      point = keys.toVector.flatten.drop(4).grouped(4).exists {
        case Vector(1025L, 0L, 1L, 2L) => true
        case _                         => false
      }
      west = tie(3) - tie(0) * scale(0) - (if point then scale(0) / 2.0 else 0.0)
      north = tie(4) + tie(1) * scale(1) + (if point then scale(1) / 2.0 else 0.0)
      _ <- Either.cond(west.isFinite && north.isFinite, (), Problem.InvalidScale)
    yield new Grid(
      west = Degrees.of(west),
      north = Degrees.of(north),
      stepX = Step.of(scale(0)),
      stepY = Step.of(scale(1)),
      width = Raster.Width.of(width.toInt),
      height = Raster.Height.of(height.toInt),
      rowOffsets = offsets,
      noData = noData
    )

  private def rows(strips: Vector[Long], perStrip: Long, height: Long, width: Long): Either[Problem, Vector[Offset]] =
    if strips.size.toLong < (height + perStrip - 1L) / perStrip then Left(Problem.MissingStrip)
    else
      Right(Vector.tabulate(height.toInt) { row =>
        Offset.of(strips((row.toLong / perStrip).toInt) + (row.toLong % perStrip) * width * 2L)
      })
