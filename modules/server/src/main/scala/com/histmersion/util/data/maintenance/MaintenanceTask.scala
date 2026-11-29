package com.histmersion
package util.data.maintenance

import com.histmersion.api.maintenance.ReindexResult
import com.histmersion.util.data.DataOwner
import io.github.iltotore.iron.*
import com.histmersion.util.database.WritePermit

trait MaintenanceTask:
  def owner: DataOwner
  def name: MaintenanceTask.Name

  def run(slice: MaintenanceSlice, site: MaintenanceSite)(using WritePermit): ReindexResult

object MaintenanceTask:

  type Name = Name.T
  object Name extends Newtype[String, Pure]
