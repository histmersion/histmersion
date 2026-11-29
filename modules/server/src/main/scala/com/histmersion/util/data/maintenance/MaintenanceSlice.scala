package com.histmersion
package util.data.maintenance

import io.github.iltotore.iron.constraint.any.Pure

final case class MaintenanceSlice(after: Option[MaintenanceSlice.After], limit: Option[MaintenanceSlice.Limit])

object MaintenanceSlice:
  type After = After.T
  object After extends Newtype[String, Pure]
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]
