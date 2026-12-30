package com.histmersion
package domain.media.data

import domain.media.assets.{AssetMergeRules, LicenceCheck}
import domain.media.links.AssetLinkMergeRules
import util.data.checks.Rule
import util.data.exchange.Entry
import util.data.exchange.Kind
import util.data.maintenance.CacheSpec
import util.data.registry.{Contribution, OwnedTable}
import util.database.Schema

object MediaProtocol:
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("media"),
    stores = Vector.empty,
    tables = Vector(
      OwnedTable.carried(Schema.Table("assets"), Kind.Asset.entry, Entry.Name("entities/pictures.ndjson")),
      OwnedTable.carried(Schema.Table("asset_links"), Kind.AssetLink.entry),
      OwnedTable.carried(Schema.Table("media_links"), Entry.Name("entities/media-links.ndjson")),
      OwnedTable.rebuildable(
        Schema.Table("media_checks"),
        OwnedTable.Reason(
          "which collection this instance last asked about a place, event or source; its imports ask again"
        )
      )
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
        Entry.Name("entities/pictures.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(53))),
        Vector(Entry.Blob.Asset)
      ),
      Entry(
        Entry.Name("entities/media-links.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(54))),
        Vector.empty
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
      AssetMergeRules.rule,
      AssetLinkMergeRules.rule
    ),
    caches = Vector(
      CacheSpec(
        Contribution.Cache.Name("thumbnails"),
        Contribution.Cache.Label("picture thumbnails"),
        CacheSpec.Holding.InTables(Vector(Schema.Table("assets"))),
        Vector.empty
      )
    ),
    checks = Vector(Rule(LicenceCheck.rule, None, Rule.Order(32)))
  )
