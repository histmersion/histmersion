package com.histmersion
package domain.media.covers

import domain.kernel.problem.Problems
import domain.kernel.rights.Attribution
import domain.media.assets.{Asset, Bytes, FigureHeader, Mime, Name, NewFigure, ProviderAsset, Rights}
import kernel.boundary.raster.Image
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
