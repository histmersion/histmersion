package com.histmersion
package domain.catalogue.events.stored

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum AssetLinkTarget(val wire: AssetLinkTarget.Wire) derives CanEqual:
  case Event extends AssetLinkTarget(AssetLinkTarget.Wire("event"))
  case Place extends AssetLinkTarget(AssetLinkTarget.Wire("place"))

object AssetLinkTarget:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
