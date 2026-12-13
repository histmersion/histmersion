package com.histmersion
package domain.media.assets

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum PictureTarget derives CanEqual:
  case Place(id: PictureTarget.Id)
  case Event(id: PictureTarget.Id)
  case Source(source: Asset.Source)

object PictureTarget:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
