package com.histmersion
package server.data

import util.data.diagnostics.Figure
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object JobsProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("util.jobs"),
    stores = Vector.empty,
    tables = Vector(OwnedTable(Schema.Table("jobs"))),
    figuresScope = Figure.Scope.Jobs
  )
