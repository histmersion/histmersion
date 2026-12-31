package com.histmersion
package server.data

import util.data.exchange.Entry
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object IdentityProtocol:
  def tombstones: Entry = Entry(
    Entry.Name("entities/tombstones.ndjson"),
    None,
    None,
    Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(0))),
    Vector.empty
  )
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("util.identity"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable.local(Schema.Table("instance"), OwnedTable.Reason("this instance's own identity")),
      OwnedTable.local(
        Schema.Table("uid_aliases"),
        OwnedTable.Reason("which foreign records this instance's merges folded into which of its own")
      ),
      OwnedTable.carried(Schema.Table("tombstones"), Entry.Name("entities/tombstones.ndjson")),
      OwnedTable.local(
        Schema.Table("alias_tombstones"),
        OwnedTable.Reason("the source aliases this instance removed, kept so its own merges do not bring them back")
      )
    ),
    carried = Vector(tombstones)
  )
