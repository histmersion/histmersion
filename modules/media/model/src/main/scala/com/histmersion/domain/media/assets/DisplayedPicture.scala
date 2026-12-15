package com.histmersion
package domain.media.assets

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class DisplayedPicture(
    asset: Id[Asset],
    target: PictureTarget,
    role: MediaRole,
    property: Option[DisplayedPicture.Property],
    item: Option[DisplayedPicture.Item],
    rank: DisplayedPicture.Rank,
    basis: Option[DisplayedPicture.Basis]
) derives CanEqual

object DisplayedPicture:
  enum Change derives CanEqual:
    case Inserted, Updated

  trait Repository:
    def links(asset: Id[Asset])(using ReadTx): Either[Problems, Vector[DisplayedPicture]]
    def displayed(target: PictureTarget, role: Option[MediaRole])(using
        ReadTx
    ): Either[Problems, Vector[DisplayedPicture]]
    def write(picture: DisplayedPicture, at: Asset.Time)(using WriteTx): Either[Problems, Change]
    def choose(source: Asset.Source, asset: Id[Asset], role: MediaRole, property: Option[Property], at: Asset.Time)(
        using WriteTx
    ): Either[Problems, DisplayedPicture]

  private[media] def same(left: DisplayedPicture, right: DisplayedPicture): Boolean =
    left.asset == right.asset && left.target == right.target && left.role == right.role

  private[media] def ordered(pictures: Vector[DisplayedPicture]): Vector[DisplayedPicture] =
    pictures.sortWith { (left, right) =>
      if left.target.word != right.target.word then left.target.word.compareTo(right.target.word) < 0
      else if left.target.key != right.target.key then left.target.key.precedes(right.target.key)
      else if left.rank != right.rank then summon[Ordering[Rank]].lt(left.rank, right.rank)
      else if left.role != right.role then left.role.word.compareTo(right.role.word) < 0
      else left.asset.precedes(right.asset)
    }

  type Property = Property.T
  object Property extends Newtype[String, Pure]
  type Item = Item.T
  object Item extends Newtype[String, Pure]
  type Rank = Rank.T
  object Rank extends Newtype[Int, Pure]:
    private[media] def in(keys: Vector[Asset.Key], key: Asset.Key): Rank = carry(keys.indexOf(key).max(0))
  type Basis = Basis.T
  object Basis extends Newtype[String, Pure]
