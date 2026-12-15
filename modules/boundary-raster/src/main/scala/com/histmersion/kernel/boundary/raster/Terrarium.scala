package com.histmersion
package kernel.boundary.raster

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.floor

object Terrarium:
  type Elevation = Elevation.T
  object Elevation extends Newtype[Float, Pure]:
    def of(value: Float): Elevation = carry(value)
    def metres(value: Elevation): Float = unwrap(value)

  def elevation(pixel: Raster.Pixel): Elevation = Elevation.of(metres(pixel).toFloat)

  def render(
      width: Raster.Width,
      height: Raster.Height,
      elevations: Vector[Elevation],
      budget: Raster.Budget
  ): Either[Raster.Problem, Raster] =
    val columns = Raster.Width.int(width)
    val rows = Raster.Height.int(height)
    if !Raster.Budget.admits(width = columns, height = rows, budget = budget) then Left(Raster.Problem.BudgetExceeded)
    else if columns.toLong * rows.toLong != elevations.size.toLong || !elevations.forall(value =>
        Elevation.metres(value).isFinite
      )
    then Left(Raster.Problem.Layout)
    else
      Raster.from(
        width = columns,
        height = rows,
        pixels = elevations.map(value => pixel(Elevation.metres(value).toDouble)),
        budget = budget
      )

  final case class Descendant private (
      depth: Descendant.Depth,
      column: Descendant.Column,
      row: Descendant.Row
  )

  object Descendant:
    type Depth = Depth.T
    object Depth extends Newtype[Int, Pure]:
      private[raster] def of(value: Int): Depth = carry(value)
      private[raster] def int(value: Depth): Int = unwrap(value)

    type Column = Column.T
    object Column extends Newtype[Long, Pure]:
      private[raster] def of(value: Long): Column = carry(value)
      private[raster] def long(value: Column): Long = unwrap(value)

    type Row = Row.T
    object Row extends Newtype[Long, Pure]:
      private[raster] def of(value: Long): Row = carry(value)
      private[raster] def long(value: Row): Long = unwrap(value)

    def from(depth: Int, column: Long, row: Long): Either[Raster.Problem, Descendant] =
      if depth < 1 || depth > 30 || column < 0L || row < 0L then Left(Raster.Problem.Dimensions)
      else Right(new Descendant(Depth.of(depth), Column.of(column), Row.of(row)))

  def resample(image: Raster, descendant: Descendant, budget: Raster.Budget): Either[Raster.Problem, Raster] =
    val width = Raster.Width.int(image.width)
    val height = Raster.Height.int(image.height)
    if !Raster.Budget.admits(width = width, height = height, budget = budget) then Left(Raster.Problem.BudgetExceeded)
    else
      val divisions = 1L << Descendant.Depth.int(descendant.depth)
      val step = 1.0 / divisions.toDouble
      val left = (Descendant.Column.long(descendant.column) % divisions).toDouble * width.toDouble / divisions.toDouble
      val top = (Descendant.Row.long(descendant.row) % divisions).toDouble * height.toDouble / divisions.toDouble
      val pixels = Vector.tabulate(width * height) { index =>
        val sourceX = coordinate(origin = left, index % width, step = step, size = width)
        val sourceY = coordinate(origin = top, index / width, step = step, size = height)
        val firstX = sourceX.toInt
        val firstY = sourceY.toInt
        val secondX = (firstX + 1).min(width - 1)
        val secondY = (firstY + 1).min(height - 1)
        val across = sourceX - firstX.toDouble
        val down = sourceY - firstY.toDouble
        val upper = mix(
          first = metres(image.pixels(firstY * width + firstX)),
          second = metres(image.pixels(firstY * width + secondX)),
          fraction = across
        )
        val lower = mix(
          first = metres(image.pixels(secondY * width + firstX)),
          second = metres(image.pixels(secondY * width + secondX)),
          fraction = across
        )
        pixel(mix(first = upper, second = lower, fraction = down))
      }
      Raster.from(width = width, height = height, pixels = pixels, budget = budget)

  private def coordinate(origin: Double, index: Int, step: Double, size: Int): Double =
    (origin + (index.toDouble + 0.5) * step - 0.5).min(size.toDouble - 1.000001).max(0.0)

  private def mix(first: Double, second: Double, fraction: Double): Double =
    first * (1.0 - fraction) + second * fraction

  private def metres(pixel: Raster.Pixel): Double =
    val channels = Raster.Pixel.int(pixel)
    ((channels >>> 16) & 255).toDouble * 256.0 + ((channels >>> 8) & 255).toDouble +
      (channels & 255).toDouble / 256.0 - 32768.0

  private def pixel(metres: Double): Raster.Pixel =
    val shifted = (metres + 32768.0).max(0.0).min(65535.996)
    val whole = floor(shifted).toInt
    val fraction = floor((shifted - whole.toDouble) * 256.0).toInt.min(255)
    Raster.Pixel.argb(0xff000000 | ((whole >>> 8) << 16) | ((whole & 255) << 8) | fraction)
