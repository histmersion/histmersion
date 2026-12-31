package com.histmersion
package server.data

import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema
import util.storage.Location

object DatabaseProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("util.database"),
    stores = Vector(
      Contribution.Store(
        Location.DatabaseCluster,
        Contribution.Store.Name("database-cluster"),
        Contribution.Store.Label("database files (bundled Postgres)"),
        Contribution.Store.Group("database"),
        None,
        Vector.empty,
        Vector.empty
      )
    ),
    tables = Vector(
      OwnedTable.local(
        Schema.Table("flyway_schema_history"),
        OwnedTable.Reason("the migrations this database has run")
      ),
      OwnedTable.rebuildable(
        Schema.Table("spatial_ref_sys"),
        OwnedTable.Reason("PostGIS's spatial reference systems, installed with the extension")
      )
    )
  )
