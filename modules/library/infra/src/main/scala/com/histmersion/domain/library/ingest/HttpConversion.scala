package com.histmersion
package domain.library.ingest

import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import domain.library.sources.Body
import domain.media.assets.{Bytes as ImageBytes, Mime, Name, NewFigure}
import kernel.Newtype
import kernel.boundary.converter.{Conversion, ConverterHttp}
import kernel.boundary.json.Base64
import util.http.{Client, Http, Url}
import util.nonempty.NonEmptyVector
import util.runtime.Live
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.annotation.tailrec
import scala.collection.immutable.ArraySeq

final class HttpConversion(http: Http, settings: Converter.Settings, ids: IdSource, figures: HttpConversion.Figures)
    extends Converter:
  private val client: ConverterHttp = ConverterHttp(
    http,
    Conversion.Settings(
      Url.lift.carried(settings.url),
      Client.Seconds.lift.rewrapped(settings.timeoutSeconds),
      Conversion.Seconds.lift.carried(settings.secondsPerPage),
      Conversion.Seconds.lift.carried(settings.secondsPerPageQuality),
      Conversion.Seconds.lift.carried(settings.secondsPerScannedPage),
      Conversion.Dpi.lift.rewrapped(settings.dpi),
      Conversion.Pixels.lift.rewrapped(settings.maxImagePx)
    ),
    ids
  )

  def health: Either[Problems, Unit] = client.health

  def thumbnails(pixels: Conversion.Pixels, timeout: Client.Seconds): NewFigure.Thumbnails =
    HttpConversion.Thumbnails(client, pixels, timeout)

  def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
    val bytes: HttpConversion.Bytes = HttpConversion.Bytes.lift.carried(original.bytes)
    client
      .convert(
        Conversion.Upload(
          Conversion.Filename.lift.carried(original.name),
          bytes.content,
          quality match
            case Converter.Quality.Fast => Conversion.Quality.Fast
            case Converter.Quality.High => Conversion.Quality.High
        )
      )
      .flatMap(document =>
        figures
          .read(document.images)
          .map(prepared =>
            document
              .into[Converter.Document]
              .withFieldComputed(_.body, value => Body.Text.lift.carried(value.markdown))
              .withFieldComputed(_.pages, value => Converter.Pages.lift.carried(value.pages))
              .withFieldComputed(_.images, value => HttpConversion.Count.images(value.images))
              .withFieldConst(_.figures, prepared)
              .withFieldUnused(_.markdown)
              .transform
          )
      )

object HttpConversion:
  final class Figures(largest: Live[ImageBytes.Limit], measure: NewFigure.Measure):
    def read(images: Vector[Conversion.Image]): Either[Problems, Vector[NewFigure]] =
      val limit = largest.current
      @tailrec def files(
          remaining: List[Conversion.Image],
          found: Vector[NewFigure]
      ): Either[Problems, Vector[NewFigure]] =
        remaining match
          case Nil           => Right(found)
          case image :: rest =>
            Encoded.lift.carried(image.base64).file match
              case Left(problems) => Left(problems)
              case Right(bytes)   =>
                val described = NewFigure.File(
                  Name.sanitized(Name.lift.carried(image.name)),
                  bytes,
                  image.width.map(NewFigure.Width.lift.carried(_)),
                  image.height.map(NewFigure.Height.lift.carried(_))
                )
                NewFigure.File.prepare(described, Mime.lift.carried(image.mime), limit) match
                  case Some(figure) =>
                    val measured = measure.file(figure.name, bytes)
                    files(
                      rest,
                      found :+ figure
                        .modify(_.width)
                        .using(_.orElse(measured.width))
                        .modify(_.height)
                        .using(_.orElse(measured.height))
                    )
                  case None =>
                    Left(
                      NonEmptyVector.one(
                        Converter.Problem.UnusableFigure(described.name, ImageBytes.size(bytes), limit)
                      )
                    )
      files(images.toList, Vector.empty)

  final class Thumbnails(client: ConverterHttp, pixels: Conversion.Pixels, timeout: Client.Seconds)
      extends NewFigure.Thumbnails:
    def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
      val bytes: Bytes = Bytes.lift.carried(figure.bytes)
      client
        .thumbnail(
          Conversion.Upload(Conversion.Filename.lift.carried(figure.name), bytes.content, Conversion.Quality.Fast),
          pixels,
          timeout
        )
        .flatMap { thumbnail =>
          for
            bytes <- Encoded.lift.carried(thumbnail.base64).decoded
            _ <- Conversion.Pixels.lift
              .parsed(thumbnail.width)
              .left
              .map(_ => NonEmptyVector.one(Converter.Problem.Unreadable))
            _ <- Conversion.Pixels.lift
              .parsed(thumbnail.height)
              .left
              .map(_ => NonEmptyVector.one(Converter.Problem.Unreadable))
            mime <- Mime
              .imageType(Mime.lift.carried(thumbnail.mime))
              .toRight(NonEmptyVector.one(Converter.Problem.Unreadable))
          yield thumbnail
            .into[NewFigure]
            .withFieldConst(_.name, figure.name)
            .withFieldConst(_.mime, mime)
            .withFieldConst(_.bytes, bytes)
            .withFieldComputed(_.width, value => Some(NewFigure.Width.lift.carried(value.width)))
            .withFieldComputed(_.height, value => Some(NewFigure.Height.lift.carried(value.height)))
            .withFieldUnused(_.base64)
            .withFieldUnused(_.mime)
            .transform
        }

  private type Bytes = Bytes.T
  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    extension (bytes: Bytes) def content: Content = Content.from(unwrap(bytes))

  private object Count extends Newtype[Int, Pure]:
    def images(images: Vector[Conversion.Image]): Converter.Images =
      val count: T = carry(images.size)
      Converter.Images.lift.carried(count)

  private object Encoded extends Newtype[String, Pure]:
    extension (encoded: T)
      def file: Either[Problems, ImageBytes] =
        Base64
          .decoded(Base64.lift.carried(encoded))
          .left
          .map(_ => NonEmptyVector.one(Converter.Problem.Unreadable))
          .map(bytes => ImageBytes.from(bytes.toVector))

      def decoded: Either[Problems, ImageBytes] =
        Base64
          .decoded(Base64.lift.carried(encoded))
          .left
          .map(_ => NonEmptyVector.one(Converter.Problem.Unreadable))
          .flatMap(bytes =>
            Either.cond(
              bytes.nonEmpty,
              ImageBytes.from(bytes.toVector),
              NonEmptyVector.one(Converter.Problem.Unreadable)
            )
          )
