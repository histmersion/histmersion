package com.histmersion
package domain.media.assets

import domain.catalogue.places.Place
import domain.kernel.entity.{Id, Revision}
import domain.kernel.paging.Paging
import domain.kernel.rights.Licence
import domain.kernel.time.Year
import kernel.{Like, Newtype}

import io.github.iltotore.iron.constraint.any.Pure

final case class MediaItem(
    uid: Id[Asset],
    revision: Revision[Asset],
    origin: Asset.Origin,
    name: Name,
    mime: Mime,
    size: Bytes.Size,
    width: Option[NewFigure.Width],
    height: Option[NewFigure.Height],
    kind: Option[Asset.Kind],
    caption: Option[Asset.Caption],
    rights: Rights,
    retrieved: Option[Asset.Retrieved],
    thumbnail: MediaItem.Thumbnail,
    targets: Vector[DisplayedPicture]
)

object MediaItem:
  enum Thumbnail derives CanEqual:
    case Stored, Absent

  final case class Query(
      provider: Option[Facet.Key],
      licence: Option[Facet.Key],
      place: Option[PictureTarget.Id],
      event: Option[PictureTarget.Id],
      text: Option[Text],
      title: Option[Title]
  )

  object Query:
    def all: Query = Query(provider = None, licence = None, place = None, event = None, text = None, title = None)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[media] def asked(text: Text): Option[Text] =
      Option.when(unwrap(text).trim.nonEmpty)(carry(unwrap(text).trim))

  type Title = Title.T
  object Title extends Newtype[String, Pure]:
    private[media] def asked(title: Title): Option[Title] =
      Option.when(unwrap(title).trim.nonEmpty)(carry(unwrap(title).trim))

  final case class Facet(key: Facet.Key, count: Paging.Total)

  object Facet:
    type Key = Key.T
    object Key extends Newtype[String, Pure]:
      private[media] def asked(key: Key): Option[Key] = Option.when(unwrap(key).trim.nonEmpty)(carry(unwrap(key).trim))

      private[media] def provider(origin: Asset.Origin): Key = origin match
        case Asset.Origin.Source(_, _, _)             => carry("source")
        case Asset.Origin.Provider(provider, _, _, _) => lift.carried(provider)

      private[media] def licence(statement: Option[Licence.Statement]): Key =
        statement.fold(carry("none"))(value =>
          val key = lift.carried(value)
          val trimmed = unwrap(key).dropWhile(_ == ' ').reverse.dropWhile(_ == ' ').reverse
          carry(if trimmed.isEmpty then "none" else trimmed)
        )

      private[media] def includes(key: Key, statement: Option[Licence.Statement]): Boolean =
        statement.exists(value => lift.carried(value) == key) ||
          (key == Key("none") && statement.forall(value => unwrap(lift.carried(value)).forall(_ == ' ')))

      private[media] def precedes(left: Key, right: Key): Boolean =
        val a = unwrap(left).codePoints().toArray
        val b = unwrap(right).codePoints().toArray
        a.iterator.zip(b.iterator).find((x, y) => x != y).fold(a.length < b.length)((x, y) => x < y)

    private[media] def counted(keys: Vector[Key]): Vector[Facet] =
      keys
        .groupMapReduce(identity)(_ => 1)(_ + _)
        .toVector
        .sortWith { (left, right) =>
          if left._2 != right._2 then left._2 > right._2 else Key.precedes(left = left._1, right = right._1)
        }
        .map((key, count) => Facet(key, Paging.Total.lift.carried(Count.of(count))))

    type Count = Count.T
    object Count extends Newtype[Int, Pure]:
      private[MediaItem] def of(count: Int): Count = carry(count)

  final case class Facets(providers: Vector[Facet], licences: Vector[Facet])

  final case class GeoQuery(
      kind: Option[Asset.Kind],
      provider: Option[Facet.Key],
      licence: Option[Facet.Key],
      from: Option[Year],
      to: Option[Year]
  )

  object GeoQuery:
    def all: GeoQuery = GeoQuery(kind = None, provider = None, licence = None, from = None, to = None)

  final case class Geo(picture: MediaItem, point: Place.Point, period: Asset.Period)

  private[media] def of(asset: Asset, targets: Vector[DisplayedPicture]): MediaItem = MediaItem(
    uid = asset.uid,
    revision = asset.revision,
    origin = asset.origin,
    name = asset.figure.name,
    mime = asset.figure.mime,
    size = Bytes.size(asset.figure.bytes),
    width = asset.figure.width,
    height = asset.figure.height,
    kind = asset.kind,
    caption = asset.caption,
    rights = asset.rights,
    retrieved = asset.retrieved,
    thumbnail = if asset.thumbnail.isDefined then Thumbnail.Stored else Thumbnail.Absent,
    targets = DisplayedPicture.ordered(targets.filter(_.asset == asset.uid))
  )

  private[media] def selected(
      origin: Asset.Origin,
      rights: Rights,
      provider: Option[Facet.Key],
      licence: Option[Facet.Key]
  ): Boolean =
    provider.forall(_ == Facet.Key.provider(origin)) && licence.forall(key => Facet.Key.includes(key, rights.statement))

  private[media] def matches(picture: MediaItem, query: Query, folding: Like.Folding): Boolean =
    val pattern = query.text.flatMap(Like.of(_, folding))
    val titled = query.title.flatMap(Like.of(_, folding))
    val providerKey = picture.origin match
      case Asset.Origin.Source(_, _, _)        => None
      case Asset.Origin.Provider(_, key, _, _) => Some(key)
    selected(picture.origin, picture.rights, provider = query.provider, licence = query.licence) &&
    query.place.forall(key => picture.targets.exists(_.target == PictureTarget.Place(key))) &&
    query.event.forall(key => picture.targets.exists(_.target == PictureTarget.Event(key))) &&
    pattern.forall(p =>
      p.matches(picture.name) || picture.rights.credit.exists(p.matches(_)) || providerKey.exists(p.matches(_))
    ) &&
    titled.forall(p => picture.caption.fold(p.matches(picture.name))(p.matches(_)))

  private[media] def precedes(left: MediaItem, right: MediaItem): Boolean =
    if left.retrieved != right.retrieved then
      (left.retrieved, right.retrieved) match
        case (Some(a), Some(b)) => summon[Ordering[Asset.Retrieved]].gt(a, b)
        case (Some(_), None)    => true
        case (None, Some(_))    => false
        case (None, None)       => false
    else
      val a = left.origin match
        case Asset.Origin.Source(source, _, _) => Some(source)
        case Asset.Origin.Provider(_, _, _, _) => None
      val b = right.origin match
        case Asset.Origin.Source(source, _, _) => Some(source)
        case Asset.Origin.Provider(_, _, _, _) => None
      if a != b then
        (a, b) match
          case (Some(x), Some(y)) => PictureTarget.Id.lift.carried(x).precedes(PictureTarget.Id.lift.carried(y))
          case (Some(_), None)    => true
          case (None, Some(_))    => false
          case (None, None)       => false
      else if left.name != right.name then Name.ordered(Vector(left.name, right.name)).headOption.contains(left.name)
      else left.uid.precedes(right.uid)

  private[media] def overlaps(period: Asset.Period, query: GeoQuery): Boolean =
    query.from.forall(from =>
      !query.to.contains(from) &&
        period.definition == Asset.Period.Definition.Stated &&
        period.end.forall(end => !from.follows(end)) &&
        query.to.forall(to => period.start.forall(start => to.follows(start)))
    )
