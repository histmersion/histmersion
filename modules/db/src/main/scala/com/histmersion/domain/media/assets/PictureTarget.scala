package com.histmersion
package domain.media.assets

import io.github.iltotore.iron.constraint.any.Pure

private[media] enum PictureTarget(val wire: PictureTarget.Wire):
  case Place extends PictureTarget(PictureTarget.Wire("place"))
  case Event extends PictureTarget(PictureTarget.Wire("event"))
  case Source extends PictureTarget(PictureTarget.Wire("source"))

private[media] object PictureTarget:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
