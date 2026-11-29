package com.histmersion
package cli

import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure

enum ImportTarget:
  case Create

  case Update(previous: Option[ImportTarget.Update.Previous])

object ImportTarget:
  enum Explicit derives CanEqual:
    case Asked, Generated
  object Explicit:
    extension (explicit: Explicit) def asked: Boolean = explicit == Asked
  object Update:
    type Previous = Previous.T
    object Previous extends Newtype[String, Pure]
