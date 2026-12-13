package com.histmersion
package domain.personal.data

import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object PersonalProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("personal"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable(Schema.Table("bookmarks")),
      OwnedTable(Schema.Table("notes")),
      OwnedTable(Schema.Table("read_marks")),
      OwnedTable(Schema.Table("ui_seen"))
    )
  )
