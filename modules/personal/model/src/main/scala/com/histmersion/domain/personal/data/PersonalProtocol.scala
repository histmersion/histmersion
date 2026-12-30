package com.histmersion
package domain.personal.data

import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object PersonalProtocol:
  private def own: OwnedTable.Reason = OwnedTable.Reason(
    "one person's own marks on this instance; a bundle shares research between instances, a backup keeps these"
  )

  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("personal"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable.local(Schema.Table("bookmarks"), own),
      OwnedTable.local(Schema.Table("notes"), own),
      OwnedTable.local(Schema.Table("read_marks"), own),
      OwnedTable.local(
        Schema.Table("ui_seen"),
        OwnedTable.Reason("which of the web page's hints this instance's browser has already shown")
      )
    )
  )
