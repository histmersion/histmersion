package com.histmersion
package util.data.registry

import util.data.maintenance.CacheSpec
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema
import util.storage.Location

object DataProtocol:
  private def merges: OwnedTable.Reason =
    OwnedTable.Reason("this instance's record of the bundles it imported, its ledger of foreign records and sessions")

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
      OwnedTable.local(Schema.Table("merges"), DataProtocol.merges),
      OwnedTable.local(Schema.Table("merge_decisions"), DataProtocol.merges),
      OwnedTable.local(Schema.Table("merge_ledger"), DataProtocol.merges),
      OwnedTable.local(Schema.Table("merge_sessions"), DataProtocol.merges)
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
