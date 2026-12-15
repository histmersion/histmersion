package com.histmersion
package domain.media.covers

import domain.kernel.problem.Problems
import domain.kernel.rights.Attribution
import domain.media.assets.{Asset, Bytes, FigureHeader, Mime, Name, NewFigure, ProviderAsset, Rights}
import domain.media.imports.MediaHttp
import kernel.boundary.raster.Image
import util.http.{Header, HttpProblem, Response, Status, Url}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*

final class CoverFiles(largest: Bytes.Limit, thumbnails: NewFigure.Thumbnails) extends CoverService.Files:
  def prepare(key: Asset.Key, bytes: Bytes): Either[Problems, ProviderAsset] =
    val vector = Bytes.vector(bytes)
    for
      _ <- Either.cond(vector.nonEmpty, (), NonEmptyVector.one(CoverService.Problem.Empty))
      _ <- Either.cond(
        Bytes.admitted(bytes, largest),
        (),
        NonEmptyVector.one(CoverService.Problem.Oversized(Bytes.size(bytes)))
      )
      encoding <- Image.Encoding.sniff(vector).toRight(NonEmptyVector.one(CoverService.Problem.NotImage))
      described = encoding match
        case Image.Encoding.Jpeg => (Mime("image/jpeg"), Name("jpeg"))
        case Image.Encoding.Png  => (Mime("image/png"), Name("png"))
        case Image.Encoding.Gif  => (Mime("image/gif"), Name("gif"))
        case Image.Encoding.Webp => (Mime("image/webp"), Name("webp"))
      (mime, extension) = described
      name = Name.calibre(key, extension)
      measured = FigureHeader.file(name, bytes)
      figure = measured.into[NewFigure].withFieldConst(_.mime, mime).transform
    yield ProviderAsset(
      provider = Asset.Provider("calibre"),
      key = key,
      figure = figure,
      thumbnail = None,
      rights = Rights(None, None, None, Some(Attribution.Credit("Cover: the local Calibre library"))),
      page = Asset.Url.calibre(key),
      original = None,
      kind = Some(Asset.Kind.Photo)
    )

  def thumbnail(key: Asset.Key, figure: NewFigure): Option[NewFigure] =
    thumbnails
      .thumbnail(figure.modify(_.name).setTo(Name.coverThumbnail(key)))
      .toOption
      .map(_.modify(_.name).setTo(figure.name))

object CoverFiles:
  final class Remote(settings: OpenLibrary.Settings, largest: Bytes.Limit, http: MediaHttp^) extends OpenLibrary.Fetch:
    def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
      val url = OpenLibrary.BaseUrl.cover(settings.images, key, settings.size)
      http.get(Url.lift.carried(url), Response.Largest.lift.carried(largest)) match
        case Left(problems) if problems.toVector.forall {
              case HttpProblem.Oversized(_) => true
              case _                        => false
            } =>
          Right(OpenLibrary.Download.Skipped(OpenLibrary.Reason.DownloadLimit))
        case Left(problems) => Left(problems)
        case Right(answer)  => downloaded(key, answer)

    private def downloaded(key: CoverChoice.Key, answer: Response): Either[Problems, OpenLibrary.Download] =
      if answer.status == Status(404) then Right(OpenLibrary.Download.Skipped(OpenLibrary.Reason.Missing))
      else if answer.status.family != Status.Family.Success then
        Left(
          NonEmptyVector.one(
            MediaHttp.Problem.Answered(
              Url.lift.carried(OpenLibrary.BaseUrl.cover(settings.images, key, settings.size)),
              answer.status
            )
          )
        )
      else
        val bytes = Bytes.from(answer.body.toBytes.toVector)
        val mime = mimeOf(answer, Mime("image/jpeg"))
        if Bytes.exceeds(bytes, largest) then
          Right(OpenLibrary.Download.Skipped(OpenLibrary.Reason.Oversized(Bytes.size(bytes))))
        else if !Mime.image(mime) then Right(OpenLibrary.Download.Skipped(OpenLibrary.Reason.NotImage(mime)))
        else
          val thumbnail = http
            .get(
              Url.lift.carried(OpenLibrary.BaseUrl.cover(settings.images, key, settings.thumbSize)),
              Response.Largest.lift.carried(largest)
            )
            .toOption
            .filter(_.status.family == Status.Family.Success)
            .filter(answer => Mime.image(mimeOf(answer, mime)))
            .filter(_.body.toBytes.nonEmpty)
            .map(answer => measured(key, Bytes.from(answer.body.toBytes.toVector), mimeOf(answer, mime)))
          Right(
            OpenLibrary.Download.Picture(
              ProviderAsset(
                Asset.Provider("open-library"),
                OpenLibrary.Key.stored(key),
                measured(key, bytes, mime),
                thumbnail,
                Rights(None, None, None, Some(Attribution.Credit("Cover: Open Library"))),
                OpenLibrary.BaseUrl.page(settings.pages, key),
                Some(OpenLibrary.original(settings, key)),
                Some(Asset.Kind.Photo)
              )
            )
          )

    private def mimeOf(answer: Response, fallback: Mime): Mime =
      answer
        .header(Header.Name("Content-Type"))
        .map(Mime.lift.carried(_))
        .map(Mime.contentType)
        .filter(_ != Mime(""))
        .getOrElse(fallback)

    private def measured(key: CoverChoice.Key, bytes: Bytes, mime: Mime): NewFigure =
      FigureHeader.file(OpenLibrary.Key.name(key), bytes).into[NewFigure].withFieldConst(_.mime, mime).transform
