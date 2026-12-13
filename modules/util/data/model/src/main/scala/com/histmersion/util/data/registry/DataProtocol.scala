package com.histmersion
package util.data.registry

import util.data.maintenance.CacheSpec
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema
import util.storage.Location

object DataProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("util.data"),
    stores = Vector(
      Contribution.Store(
        Location.Backups,
        Contribution.Store.Name("backups"),
        Contribution.Store.Label("backups"),
        Contribution.Store.Group("backups"),
        None,
        Vector.empty,
        Vector.empty
      ),
      Contribution.Store(
        Location.Bundles,
        Contribution.Store.Name("bundles"),
        Contribution.Store.Label("bundle scratch"),
        Contribution.Store.Group("corpus"),
        None,
        Vector.empty,
        Vector.empty
      )
    ),
    tables = Vector(
      OwnedTable(Schema.Table("merges")),
      OwnedTable(Schema.Table("merge_decisions")),
      OwnedTable(Schema.Table("merge_ledger")),
      OwnedTable(Schema.Table("merge_sessions"))
    ),
    caches = Vector(
      CacheSpec(
        Contribution.Cache.Name("storage"),
        Contribution.Cache.Label("storage figures"),
        CacheSpec.Holding.InMemory,
        Vector(CacheSpec.Event.Expired)
      )
    )
  )
