package com.histmersion
package domain.personal.data

import util.data.exchange.Entry
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object PersonalProtocol:
  def notes: Entry.Name = Entry.Name("entities/notes.ndjson")
  def bookmarks: Entry.Name = Entry.Name("entities/bookmarks.ndjson")
  def marks: Entry.Name = Entry.Name("entities/read-marks.ndjson")

  private def entry(name: Entry.Name, table: Schema.Table, rank: Entry.Rank): Entry =
    Entry(name, None, Some(table), Vector(Entry.Step(Entry.Stage.AfterBlobs, rank)), Vector.empty)

  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("personal"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable.carried(Schema.Table("bookmarks"), bookmarks),
      OwnedTable.carried(Schema.Table("notes"), notes),
      OwnedTable.carried(Schema.Table("read_marks"), marks),
      OwnedTable.local(
        Schema.Table("ui_seen"),
        OwnedTable.Reason("which of the web page's hints this instance's browser has already shown")
      )
    ),
    carried = Vector(
      entry(notes, Schema.Table("notes"), Entry.Rank(110)),
      entry(bookmarks, Schema.Table("bookmarks"), Entry.Rank(111)),
      entry(marks, Schema.Table("read_marks"), Entry.Rank(112))
    )
  )
