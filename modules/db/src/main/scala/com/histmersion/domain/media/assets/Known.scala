package com.histmersion
package domain.media.assets

import io.github.iltotore.iron.constraint.any.Pure

final case class Known(uid: Known.Uid, license: Option[Known.License])

object Known:
  export MediaItemRow.Uid
  type License = License.T
  object License extends Newtype[String, Pure]
