package com.histmersion
package server.data

import util.data.backup.BackupShare
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object LogProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("util.log"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable(Schema.Table("log_events")),
      OwnedTable(Schema.Table("log_writes")),
      OwnedTable(Schema.Table("log_counts"))
    ),
    backup = BackupShare(
      Vector.empty,
      Vector.empty,
      Vector(Schema.Table("log_events"), Schema.Table("log_writes"), Schema.Table("log_counts"))
    )
  )
