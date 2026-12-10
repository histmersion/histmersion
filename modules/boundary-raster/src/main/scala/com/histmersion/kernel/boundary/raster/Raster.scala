package com.histmersion.kernel.boundary.raster

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Raster private (width: Raster.Width, height: Raster.Height, pixels: Vector[Raster.Pixel])

object Raster:
  type Width = Width.T
  object Width extends Newtype[Int, Pure]:
    private[raster] def of(value: Int): Width = carry(value)
    def int(value: Width): Int = unwrap(value)

  type Height = Height.T
  object Height extends Newtype[Int, Pure]:
    private[raster] def of(value: Int): Height = carry(value)
    def int(value: Height): Int = unwrap(value)

  type Pixel = Pixel.T
  object Pixel extends Newtype[Int, Pure]:
    def argb(value: Int): Pixel = carry(value)
    def int(value: Pixel): Int = unwrap(value)

  type Budget = Budget.T
  object Budget extends Newtype[Int, Pure]:
    def admits(width: Int, height: Int, budget: Budget): Boolean =
      width > 0 && height > 0 && width.toLong * height.toLong <= unwrap(budget).toLong &&
        height.toLong * (width.toLong * 4L + 1L) <= Int.MaxValue.toLong

  enum Problem extends KernelProblem derives CanEqual:
    case Signature, Header, Unsupported, Checksum, Truncated, Dimensions, BudgetExceeded, Deflate, Filter, Layout,
      Trailing

    def outcome: Outcome = Outcome.Usage

  def from(width: Int, height: Int, pixels: Vector[Pixel], budget: Budget): Either[Problem, Raster] =
    if width <= 0 || height <= 0 then Left(Problem.Dimensions)
    else if !Budget.admits(width = width, height = height, budget = budget) then Left(Problem.BudgetExceeded)
    else if width.toLong * height.toLong != pixels.size.toLong then Left(Problem.Layout)
    else Right(new Raster(Width.of(width), Height.of(height), pixels))
