package com.histmersion
package domain.media.imports

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.media.assets.{Asset, Bytes, FigureHeader, Mime, Name, NewFigure}
import kernel.Newtype
import plugin.api.{Http, MediaItem, MediaMatchRule}
import util.nonempty.NonEmptyVector
import util.plugins.guard.MediaCall

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

final class PluginRenditions(
    called: MediaCall,
    provider: Asset.Provider,
    http: Http^,
    largest: PluginRenditions.Limit,
    fallback: PluginRenditions.Fallback,
    thumbnails: NewFigure.Thumbnails^,
    rule: MediaMatchRule = MediaMatchRule.Museum
) extends PluginCollection.Renditions:
  import PluginRenditions.*

  def download(item: MediaItem): Either[Problems, CollectionImport.Downloaded] =
    val key = Asset.Key.lift.carried(item.key)
    val name = rule match
      case MediaMatchRule.Own                                                         => Name.own(key)
      case MediaMatchRule.Museum | MediaMatchRule.Map(_) | MediaMatchRule.PlaceIds(_) =>
        Name.provider(provider, key, Name.lift.carried(item.title))
    if item.rendition.flatMap(_.bytes).exists(size => Limit.exceeds(largest, size.plain)) then
      Left(NonEmptyVector.one(Problem.Oversized(key)))
    else
      for
        url <- item.imageUrl.toRight(NonEmptyVector.one(Problem.NoImage(key)))
        original <- read(Http.Url.lift.carried(url), name, key, item.rendition.map(r => Mime.lift.carried(r.mime)))
          .map(described(_, item, Rendition.Original))
      yield
        val own = item.thumbUrl
          .flatMap(url => read(Http.Url.lift.carried(url), name, key, None).toOption)
          .map(described(_, item, Rendition.Thumbnail))
        val thumbnail = own.orElse {
          fallback match
            case Fallback.None      => None
            case Fallback.Converter =>
              thumbnails
                .thumbnail(original.into[NewFigure].withFieldConst(_.name, Name.importThumbnail(key)).transform)
                .toOption
        }
        CollectionImport.Downloaded(original, thumbnail)

  private def described(figure: NewFigure, item: MediaItem, rendition: Rendition): NewFigure = rule match
    case MediaMatchRule.Own =>
      item.rendition.fold(figure) { metadata =>
        figure
          .into[NewFigure]
          .withFieldConst(
            _.width,
            rendition match
              case Rendition.Original  => metadata.width.map(NewFigure.Width.lift.carried(_))
              case Rendition.Thumbnail => metadata.thumbWidth.map(NewFigure.Width.lift.carried(_))
          )
          .withFieldConst(
            _.height,
            rendition match
              case Rendition.Original  => metadata.height.map(NewFigure.Height.lift.carried(_))
              case Rendition.Thumbnail => metadata.thumbHeight.map(NewFigure.Height.lift.carried(_))
          )
          .transform
      }
    case MediaMatchRule.Museum | MediaMatchRule.Map(_) | MediaMatchRule.PlaceIds(_) => figure

  private def read(url: Http.Url, name: Name, key: Asset.Key, defaultMime: Option[Mime]): Either[Problems, NewFigure] =
    called
      .download(url, http)
      .flatMap { answer =>
        val bytes = Bytes.from(answer.body.plain.toVector)
        val mime = Mime.contentType(
          answer.headers
            .get(Http.Header.Name("content-type"))
            .map(Mime.lift.carried(_))
            .orElse(defaultMime)
            .getOrElse(Mime("image/jpeg"))
        )
        if !Limit.admits(largest, answer.body.plain.length.toLong) then Left(NonEmptyVector.one(Problem.Oversized(key)))
        else if !Mime.image(mime) then Left(NonEmptyVector.one(Problem.NotImage(key, mime)))
        else
          val header = FigureHeader.file(name, bytes)
          Right(NewFigure(name, mime, bytes, header.width, header.height))
      }

object PluginRenditions:
  private enum Rendition derives CanEqual:
    case Original, Thumbnail

  type Limit = Limit.T
  object Limit extends Newtype[Long, Pure]:
    private[imports] def admits(limit: Limit, bytes: Long): Boolean = bytes > 0 && bytes <= unwrap(limit)
    private[imports] def exceeds(limit: Limit, bytes: Long): Boolean = bytes > unwrap(limit)

  enum Fallback derives CanEqual:
    case None, Converter

  enum Problem extends KernelProblem derives CanEqual:
    case NoImage(key: Asset.Key)
    case Oversized(key: Asset.Key)
    case NotImage(key: Asset.Key, mime: Mime)
    def outcome: Outcome = Outcome.Usage
