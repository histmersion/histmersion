package com.histmersion
package domain.media.assets

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.TwoCases

final case class SourceFigure(
    uid: SourceFigure.Uid,
    name: SourceFigure.Name,
    width: Option[SourceFigure.Width],
    height: Option[SourceFigure.Height],
    hasThumb: SourceFigure.HasThumb
)

object SourceFigure:
  export MediaItemRow.Uid
  export AssetInfoRow.Name
  type Width = Width.T
  object Width extends Newtype[Int, Pure]
  type Height = Height.T
  object Height extends Newtype[Int, Pure]
  enum HasThumb derives CanEqual:
    case WithThumb, WithoutThumb
  object HasThumb extends TwoCases[HasThumb]:
    extension (hasThumb: HasThumb) def hasThumb: Boolean = hasThumb == WithThumb
