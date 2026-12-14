package com.histmersion
package domain.media.assets

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import java.util.Locale

import scala.math.{min, round}

object Iiif:
  enum Problem extends KernelProblem derives CanEqual:
    case Region, Size, Rotation, Format, Outside, Budget, Corrupt, Encoding
    def outcome: Outcome = Outcome.Usage

  type Dimension = Dimension.T
  object Dimension extends Newtype[Int, Positive]:
    private[assets] def int(value: Dimension): Int = unwrap(value)
    private[assets] def option(value: Int): Option[Dimension] = refine(value).toOption

  type Coordinate = Coordinate.T
  object Coordinate extends Newtype[Int, Pure]:
    private[assets] def int(value: Coordinate): Int = unwrap(value)
    private[assets] def of(value: Int): Coordinate = carry(value)

  final case class Extent(width: Dimension, height: Dimension)
  final case class Crop(x: Coordinate, y: Coordinate, width: Dimension, height: Dimension):
    def extent: Extent = Extent(width = width, height = height)

  enum Region derives CanEqual:
    case Full
    case Pixels(x: Coordinate, y: Coordinate, width: Dimension, height: Dimension)

    def resolve(source: Extent): Either[Problem, Crop] = this match
      case Full => Right(Crop(x = Coordinate.of(0), y = Coordinate.of(0), width = source.width, height = source.height))
      case Pixels(x, y, width, height) =>
        clipped(
          source,
          x = Coordinate.int(x),
          y = Coordinate.int(y),
          width = Dimension.int(width),
          height = Dimension.int(height)
        )

    private def clipped(source: Extent, x: Int, y: Int, width: Int, height: Int): Either[Problem, Crop] =
      val cx = x.max(0).min(Dimension.int(source.width))
      val cy = y.max(0).min(Dimension.int(source.height))
      for
        w <- Dimension.option(width.min(Dimension.int(source.width) - cx)).toRight(Problem.Outside)
        h <- Dimension.option(height.min(Dimension.int(source.height) - cy)).toRight(Problem.Outside)
      yield Crop(x = Coordinate.of(cx), y = Coordinate.of(cy), width = w, height = h)

  enum Size derives CanEqual:
    case Max, ScaleUp
    case Width(width: Dimension)
    case Height(height: Dimension)
    case Exact(width: Dimension, height: Dimension)
    case BestFit(width: Dimension, height: Dimension)

    def resolve(source: Extent): Either[Problem, Extent] =
      def scaled(ratio: Double): Either[Problem, Extent] =
        val width = round(Dimension.int(source.width) * ratio).max(1L)
        val height = round(Dimension.int(source.height) * ratio).max(1L)
        if width > Int.MaxValue || height > Int.MaxValue then Left(Problem.Budget)
        else
          for
            w <- Dimension.option(width.toInt).toRight(Problem.Size)
            h <- Dimension.option(height.toInt).toRight(Problem.Size)
          yield Extent(width = w, height = h)
      this match
        case Max | ScaleUp          => Right(source)
        case Width(width)           => scaled(Dimension.int(width).toDouble / Dimension.int(source.width))
        case Height(height)         => scaled(Dimension.int(height).toDouble / Dimension.int(source.height))
        case Exact(width, height)   => Right(Extent(width = width, height = height))
        case BestFit(width, height) =>
          scaled(
            min(
              Dimension.int(width).toDouble / Dimension.int(source.width),
              Dimension.int(height).toDouble / Dimension.int(source.height)
            )
          )

  enum Format derives CanEqual:
    case Jpeg, Png

  type ByteBudget = ByteBudget.T
  object ByteBudget extends Newtype[Int, Positive]

  type PixelBudget = PixelBudget.T
  object PixelBudget extends Newtype[Long, Positive]

  final case class Budget(
      inputBytes: ByteBudget,
      inputPixels: PixelBudget,
      outputPixels: PixelBudget,
      outputBytes: ByteBudget
  )

  type PublicUrl = PublicUrl.T
  object PublicUrl extends Newtype[String, Pure]

  final case class Settings(publicUrl: PublicUrl, budget: Budget)
  final case class Profile(context: PublicUrl, protocol: PublicUrl)

  trait Renderer:
    def profile: Profile
    def info(bytes: Bytes, budget: Budget): Either[Problem, Extent]
    def image(bytes: Bytes, request: Request, budget: Budget): Either[Problem, Bytes]

  final case class Request(region: Region, size: Size, format: Format)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[assets] def of(value: String): Text = carry(value)
    def region(text: Text): Either[Problem, Region] =
      val raw = unwrap(text).trim.toLowerCase(Locale.ROOT)
      raw match
        case "full" | "square" => Right(Region.Full)
        case value             =>
          value.split(",", -1).toVector match
            case Vector(xs, ys, ws, hs) =>
              (for
                x <- xs.toIntOption
                y <- ys.toIntOption
                w <- ws.toIntOption.flatMap(Dimension.option)
                h <- hs.toIntOption.flatMap(Dimension.option)
              yield Region.Pixels(x = Coordinate.of(x), y = Coordinate.of(y), width = w, height = h))
                .toRight(Problem.Region)
            case _ => Left(Problem.Region)

    def size(text: Text): Either[Problem, Size] =
      def dimension(raw: String): Option[Dimension] = raw.toIntOption.flatMap(Dimension.option)
      val raw = unwrap(text).trim
      raw match
        case "max"  => Right(Size.Max)
        case "^max" => Right(Size.ScaleUp)
        case value  =>
          val best = value.startsWith("!")
          (if best then value.drop(1) else value).split(",", -1).toVector match
            case Vector(w, "") if !best => dimension(w).map(Size.Width(_)).toRight(Problem.Size)
            case Vector("", h) if !best => dimension(h).map(Size.Height(_)).toRight(Problem.Size)
            case Vector(w, h)           =>
              (for width <- dimension(w); height <- dimension(h)
              yield
                if best then Size.BestFit(width = width, height = height)
                else Size.Exact(width = width, height = height)).toRight(Problem.Size)
            case _ => Left(Problem.Size)

    def rotation(text: Text): Either[Problem, Unit] =
      Either.cond(unwrap(text).trim == "0", (), Problem.Rotation)

    def format(text: Text): Either[Problem, Format] = unwrap(text) match
      case s"default.$extension" =>
        extension.trim.toLowerCase(Locale.ROOT) match
          case "jpg" | "jpeg" => Right(Format.Jpeg)
          case "png"          => Right(Format.Png)
          case _              => Left(Problem.Format)
      case _ => Left(Problem.Format)

    def request(region: Text, size: Text, rotation: Text, filename: Text): Either[Problem, Request] =
      for
        f <- format(filename)
        r <- Text.region(region)
        s <- Text.size(size)
        _ <- Text.rotation(rotation)
      yield Request(r, s, f)
