package com.histmersion
package util.data.exchange

import java.util.UUID
import io.github.iltotore.iron.constraint.any.Pure

enum BundleScope:
  case All
  case Since(at: BundleScope.Since.At)
  case Uids(uids: List[UUID])

object BundleScope:
  object Since:
    type At = At.T
    object At extends Newtype[String, Pure]
