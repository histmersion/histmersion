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
      OwnedTable(Schema.Table("instance")),
      OwnedTable(Schema.Table("uid_aliases")),
      OwnedTable(Schema.Table("tombstones")),
      OwnedTable(Schema.Table("alias_tombstones"))
    ),
    carried = Vector(tombstones)
  )
