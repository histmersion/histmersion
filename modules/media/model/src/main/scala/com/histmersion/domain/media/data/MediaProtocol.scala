package com.histmersion
package domain.media.data

import util.data.checks.Rule
import util.data.exchange.Entry
import util.data.exchange.Kind
import util.data.exchange.MergeRule
import util.data.maintenance.CacheSpec
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object MediaProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("media"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable(Schema.Table("assets")),
      OwnedTable(Schema.Table("asset_links")),
      OwnedTable(Schema.Table("media_links")),
      OwnedTable(Schema.Table("media_checks"))
    ),
    carried = Vector(
      Entry(
        Entry.Name("entities/assets.ndjson"),
        Some(Kind.Asset),
        Some(Schema.Table("assets")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(51))),
        Vector(Entry.Blob.Asset)
      ),
      Entry(
        Entry.Name("entities/asset-links.ndjson"),
        Some(Kind.AssetLink),
        Some(Schema.Table("asset_links")),
        Vector(Entry.Step(Entry.Stage.AfterBlobs, Entry.Rank(102))),
        Vector.empty
      )
    ),
    mergeRules = Vector(
      MergeRule(
        Kind.Asset,
        Some(MergeRule.Label(Schema.Table("assets"), Schema.Column("name"))),
        MergeRule.Referable.Yes,
        MergeRule.Planning.Active
      ),
      MergeRule(Kind.AssetLink, None, MergeRule.Referable.No, MergeRule.Planning.Inactive)
    ),
    caches = Vector(
      CacheSpec(
        Contribution.Cache.Name("thumbnails"),
        Contribution.Cache.Label("picture thumbnails"),
        CacheSpec.Holding.InTables(Vector(Schema.Table("assets"))),
        Vector.empty
      )
    ),
    checks = Vector(Rule(Rule.Name("media-licence"), None, Rule.Order(32)))
  )
