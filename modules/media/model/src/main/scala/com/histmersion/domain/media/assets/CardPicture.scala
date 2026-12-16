package com.histmersion
package domain.media.assets

import domain.kernel.paging.Paging

import hearth.kindlings.optics.syntax.*

final case class CardPicture(picture: MediaItem, role: MediaRole)

object CardPicture:
  private[media] def of(asset: Asset, role: MediaRole): CardPicture =
    CardPicture(
      MediaItem
        .of(asset, Vector.empty)
        .modify(_.width)
        .setTo(asset.thumbnail.flatMap(_.width).orElse(asset.figure.width))
        .modify(_.height)
        .setTo(asset.thumbnail.flatMap(_.height).orElse(asset.figure.height)),
      role
    )

  final case class Query(
      target: PictureTarget,
      alternatives: Vector[PictureTarget.Id],
      items: Vector[DisplayedPicture.Item],
      limit: Paging.Size
  )

  private[media] def eligible(picture: DisplayedPicture, query: Query): Boolean =
    picture.target == query.target || (query.target match
      case PictureTarget.Place(_) =>
        picture.target match
          case PictureTarget.Place(id) => query.alternatives.contains(id) || picture.item.exists(query.items.contains)
          case PictureTarget.Event(_) | PictureTarget.Source(_) => false
      case PictureTarget.Event(_) | PictureTarget.Source(_) => false)

  private def before(
      left: (Asset, DisplayedPicture),
      right: (Asset, DisplayedPicture),
      query: Query,
      choosing: Choosing
  ): Boolean =
    val ownLeft = left._2.target == query.target
    val ownRight = right._2.target == query.target
    if choosing == Choosing.Asset && ownLeft != ownRight then ownLeft
    else if left._2.role != right._2.role then left._2.role.ordinal < right._2.role.ordinal
    else if ownLeft != ownRight then ownLeft
    else if left._2.rank != right._2.rank then summon[Ordering[DisplayedPicture.Rank]].lt(left._2.rank, right._2.rank)
    else if left._1.uid != right._1.uid then left._1.uid.precedes(right._1.uid)
    else left._2.target.key.precedes(right._2.target.key)

  private enum Choosing derives CanEqual:
    case Asset, Card

  private[media] def selected(
      assets: Vector[Asset],
      pictures: Vector[DisplayedPicture],
      query: Query
  ): Vector[CardPicture] =
    val indexed = assets.map(asset => asset.uid -> asset).toMap
    val candidates = pictures
      .filter(eligible(_, query))
      .flatMap(link =>
        indexed
          .get(link.asset)
          .filter(asset =>
            asset.thumbnail.nonEmpty || (query.target match
              case PictureTarget.Source(_)                         => true
              case PictureTarget.Place(_) | PictureTarget.Event(_) => false)
          )
          .map(_ -> link)
      )
    val selected = candidates
      .groupBy(_._1.uid)
      .values
      .toVector
      .flatMap { entries =>
        entries.sortWith((left, right) => before(left = left, right = right, query, Choosing.Asset)).headOption
      }
      .sortWith((left, right) => before(left = left, right = right, query, Choosing.Card))
    query.limit.first(selected.map((asset, link) => of(asset, link.role)))
