package com.histmersion
package domain.media.assets

import api.kernel.time.Year as WireYear
import api.media.assets.{Asset as WireAsset, Blob}
import api.media.pictures.{Picture, PictureOperations}
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import kernel.{Newtype, Refusal}
import kernel.boundary.json.Uuid
import util.nonempty.NonEmptyVector

final class PictureControllers(reads: ReadService, pictures: PictureService, limits: PictureControllers.Limits):
  import PictureControllers.*

  def list(filters: PictureOperations.Filters, page: PictureOperations.Page): Either[Problems, Picture.Page] =
    val (provider, licence, place, event, text) = filters
    val (limit, offset) = page
    for
      from <- offset.fold[Either[Problems, Paging.Offset]](Right(Paging.Offset(0)))(asked =>
        Right(Paging.Offset.lift.parsed(asked).getOrElse(Paging.Offset(0)))
      )
      found <- reads.list(
        MediaItem.Query(
          provider = provider.flatMap(value => MediaItem.Facet.Key.asked(MediaItem.Facet.Key.lift.carried(value))),
          licence = licence.flatMap(value => MediaItem.Facet.Key.asked(MediaItem.Facet.Key.lift.carried(value))),
          place = place.flatMap(value => PictureTarget.Id.asked(PictureTarget.Id.lift.carried(value))),
          event = event.flatMap(value => PictureTarget.Id.asked(PictureTarget.Id.lift.carried(value))),
          text = text.flatMap(value => MediaItem.Text.asked(MediaItem.Text.lift.carried(value)))
        ),
        Paging(size = size(limit, limits.list), from = from)
      )
    yield Picture.Page(
      if found.items.isEmpty then Picture.Count(0) else Picture.Count.lift.carried(found.total),
      found.items.map(wire),
      Picture.Offset.lift.carried(from),
      Paging(size = size(limit, limits.list), from = from)
        .next(found.total)
        .map(next => Picture.Offset.lift.carried(next.from))
    )

  def show(asked: Picture.Reference): Either[Problems, Picture] = uid(asked).flatMap(reads.show).map(wire)

  def facets: Either[Problems, Picture.Facets] = reads.facets.map(found =>
    Picture.Facets(
      providers = found.providers.map(wire),
      licences = found.licences.map(wire)
    )
  )

  def geo(window: PictureOperations.Window, limit: Option[Picture.Limit]): Either[Problems, Vector[Picture.Geo]] =
    val (kind, provider, licence, from, to) = window
    for
      start <- year(from)
      end <- year(to)
      found <- reads.geo(
        MediaItem.GeoQuery(
          kind = kind.map(domainKind),
          provider = provider.flatMap(value => MediaItem.Facet.Key.asked(MediaItem.Facet.Key.lift.carried(value))),
          licence = licence.flatMap(value => MediaItem.Facet.Key.asked(MediaItem.Facet.Key.lift.carried(value))),
          from = start,
          to = end
        ),
        size(limit, limits.geo)
      )
    yield found.map { found =>
      val picture = wire(found.picture)
      Picture.Geo(
        citekey = picture.citekey,
        assetName = picture.name,
        kind = picture.kind,
        lat = WireAsset.Latitude.lift.carried(found.point.lat),
        lon = WireAsset.Longitude.lift.carried(found.point.lon),
        periodStart = found.period.start.map(WireYear.lift.carried(_)),
        periodEnd = found.period.end.map(WireYear.lift.carried(_)),
        caption = picture.caption,
        uid = picture.uid,
        provider = picture.provider,
        license = picture.license,
        credit = picture.credit,
        thumbUrl = picture.thumbUrl,
        fileUrl = Some(picture.fileUrl),
        sourceUrl = picture.sourceUrl,
        licenseUrl = picture.licenseUrl,
        author = picture.author
      )
    }

  def file(asked: Picture.Reference): Either[Problems, (Blob.Bytes, WireAsset.Mime)] =
    uid(asked).flatMap(pictures.file).map(binary)

  def thumbnail(asked: Picture.Reference): Either[Problems, (Blob.Bytes, WireAsset.Mime)] =
    uid(asked).flatMap(pictures.thumbnail).map(binary)

  private def size(asked: Option[Picture.Limit], fallback: Paging.Size): Paging.Size =
    Paging.Size.capped(
      size = Paging.Asked.size(asked.map(Paging.Asked.lift.carried(_)), fallback),
      maximum = limits.maximum
    )

object PictureControllers:
  final case class Limits(list: Paging.Size, geo: Paging.Size, maximum: Paging.Size)

  object Limits:
    def of(maximum: Paging.Size): Limits = Limits(list = Paging.Size(50), geo = Paging.Size(200), maximum = maximum)

  enum Problem extends KernelProblem derives CanEqual:
    case Malformed(newtype: Newtype.Name)
    case NoPicture(asked: Picture.Reference)
    def outcome: Outcome = this match
      case Malformed(_) => Outcome.Usage
      case NoPicture(_) => Outcome.NotFound

  private def uid(asked: Picture.Reference): Either[Problems, Id[Asset]] =
    Uuid.parsed(Uuid.lift.carried(asked)).map(Id.of[Asset]).toRight(NonEmptyVector.one(Problem.NoPicture(asked)))

  private def refused[T](refusal: Refusal[T]): Problems = NonEmptyVector.one(Problem.Malformed(refusal.newtype))

  private def year(asked: Option[WireYear]): Either[Problems, Option[Year]] =
    asked.fold[Either[Problems, Option[Year]]](Right(None))(asked =>
      Year.lift.parsed(asked).left.map(refused).map(Some(_))
    )

  private def binary(figure: NewFigure): (Blob.Bytes, WireAsset.Mime) =
    (Blob.Bytes.lift.carried(figure.bytes), WireAsset.Mime.lift.carried(figure.mime))

  private def wire(facet: MediaItem.Facet): Picture.Facet = Picture.Facet(
    Picture.Filter.lift.carried(facet.key),
    Picture.Count.lift.carried(facet.count),
    Picture.Allowed(literal = true)
  )

  private def wire(found: MediaItem): Picture =
    val (source, provider, key, page, original) = found.origin match
      case Asset.Origin.Source(source, page, original) =>
        (Some(WireAsset.Source.lift.carried(source)), None, None, page, original)
      case Asset.Origin.Provider(provider, key, page, original) =>
        (None, Some(Picture.Provider.lift.carried(provider)), Some(Picture.Key.lift.carried(key)), page, original)
    val uid = WireAsset.Uid.lift.carried(found.uid)
    Picture(
      uid = WireAsset.Uid.lift.carried(found.uid),
      revision = WireAsset.Revision.lift.carried(found.revision),
      name = WireAsset.Name.lift.carried(found.name),
      mime = WireAsset.Mime.lift.carried(found.mime),
      bytes = WireAsset.ByteCount.lift.carried(found.size),
      citekey = source,
      provider = provider,
      providerKey = key,
      width = found.width.map(WireAsset.Width.lift.carried(_)),
      height = found.height.map(WireAsset.Height.lift.carried(_)),
      kind = found.kind.map(wireKind),
      caption = found.caption.map(WireAsset.Caption.lift.carried(_)),
      license = found.rights.statement.map(WireAsset.License.lift.carried(_)),
      licenseUrl = found.rights.url.map(Picture.Url.lift.carried(_)),
      author = found.rights.author.map(Picture.Author.lift.carried(_)),
      credit = found.rights.credit.map(Picture.Credit.lift.carried(_)),
      sourceUrl = page.map(Picture.Url.lift.carried(_)),
      originalUrl = original.map(Picture.Url.lift.carried(_)),
      retrievedAt = found.retrieved.map(at => WireAsset.At.seconds(WireAsset.At.lift.carried(at))),
      thumbUrl = Option.when(found.thumbnail == MediaItem.Thumbnail.Stored)(
        Picture.Url.thumbnail(uid)
      ),
      fileUrl = Picture.Url.file(uid),
      targets = found.targets.map(wire)
    )

  private def wire(found: DisplayedPicture): Picture.Target = Picture.Target(
    targetType = found.target match
      case PictureTarget.Place(_)  => Picture.TargetType.Place
      case PictureTarget.Event(_)  => Picture.TargetType.Event
      case PictureTarget.Source(_) => Picture.TargetType.Source,
    targetId = Picture.Key.lift.carried(found.target.key),
    role = found.role match
      case MediaRole.Image        => Picture.Role.Image
      case MediaRole.AerialView   => Picture.Role.AerialView
      case MediaRole.Plan         => Picture.Role.Plan
      case MediaRole.LocatorMap   => Picture.Role.LocatorMap
      case MediaRole.RouteMap     => Picture.Role.RouteMap
      case MediaRole.Depiction    => Picture.Role.Depiction
      case MediaRole.Object       => Picture.Role.Object
      case MediaRole.Map          => Picture.Role.Map
      case MediaRole.Cover        => Picture.Role.Cover
      case MediaRole.Illustration => Picture.Role.Illustration,
    property = found.property.map(Picture.Target.Property.lift.carried(_)),
    item = found.item.map(Picture.Target.Item.lift.carried(_)),
    basis = found.basis.map(Picture.Target.Basis.lift.carried(_))
  )

  private def wireKind(kind: Asset.Kind): WireAsset.Kind = kind match
    case Asset.Kind.Figure => WireAsset.Kind.Figure
    case Asset.Kind.Photo  => WireAsset.Kind.Photo
    case Asset.Kind.Map    => WireAsset.Kind.Map
    case Asset.Kind.Plan   => WireAsset.Kind.Plan
    case Asset.Kind.Scan   => WireAsset.Kind.Scan

  private def domainKind(kind: WireAsset.Kind): Asset.Kind = kind match
    case WireAsset.Kind.Figure => Asset.Kind.Figure
    case WireAsset.Kind.Photo  => Asset.Kind.Photo
    case WireAsset.Kind.Map    => Asset.Kind.Map
    case WireAsset.Kind.Plan   => Asset.Kind.Plan
    case WireAsset.Kind.Scan   => Asset.Kind.Scan
