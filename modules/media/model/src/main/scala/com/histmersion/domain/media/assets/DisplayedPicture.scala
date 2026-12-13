package com.histmersion
package domain.media.assets

import domain.kernel.entity.Id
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
)

object DisplayedPicture:
  type Property = Property.T
  object Property extends Newtype[String, Pure]
  type Item = Item.T
  object Item extends Newtype[String, Pure]
  type Rank = Rank.T
  object Rank extends Newtype[Int, Pure]
  type Basis = Basis.T
  object Basis extends Newtype[String, Pure]
