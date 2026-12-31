package com.histmersion
package server.data

import util.data.diagnostics.Figure
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object JobsProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("util.jobs"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable.local(Schema.Table("jobs"), OwnedTable.Reason("the background jobs this instance ran and runs"))
    ),
    figuresScope = Figure.Scope.Jobs
  )
