package com.histmersion
package server.data

import util.data.backup.Backup
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object LogProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("util.log"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable.local(Schema.Table("log_events"), OwnedTable.Reason("this instance's own log")),
      OwnedTable.local(Schema.Table("log_writes"), OwnedTable.Reason("this instance's own log")),
      OwnedTable.local(Schema.Table("log_counts"), OwnedTable.Reason("this instance's own log"))
    ),
    backup = Backup.Share(
      Vector.empty,
      Vector.empty,
      Vector(Schema.Table("log_events"), Schema.Table("log_writes"), Schema.Table("log_counts"))
    )
  )
