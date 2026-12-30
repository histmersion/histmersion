package com.histmersion
package domain.catalogue.data

import util.data.checks.Rule
import util.data.diagnostics.Figure
import util.data.exchange.Entry
import util.data.exchange.Kind
import util.data.exchange.MergeRule
import util.data.maintenance.CacheSpec
import util.data.registry.{AliasFamily, Contribution, OwnedTable}
import util.database.Schema

object CatalogueProtocol:
  def overrides: Entry.Name = Entry.Name("entities/place-overrides.ndjson")
  def removals: Entry.Name = Entry.Name("entities/place-removals.ndjson")
  def gazetteerAliases: Entry.Name = Entry.Name("entities/gazetteer-aliases.ndjson")

  private def auxiliary(name: Entry.Name, rank: Entry.Rank): Entry =
    Entry(name, None, None, Vector(Entry.Step(Entry.Stage.Rows, rank)), Vector.empty)

  private def seed: OwnedTable.Reason =
    OwnedTable.Reason(
      "gazetteer rows loaded from the seed, the pinned extracts and the drop folder, loaded again there"
    )
  private def tiles: OwnedTable.Reason =
    OwnedTable.Reason("the map's tile caches and their invalidation queue, built again from the carried rows")

  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("catalogue"),
    stores = CatalogueData.contribution.stores,
    tables = Vector(
      OwnedTable.carried(
        Schema.Table("places"),
        Kind.Place.entry,
        Entry.Name("entities/site-types.ndjson"),
        CatalogueProtocol.overrides
      ),
      OwnedTable.carried(
        Schema.Table("place_aliases"),
        Entry.Name("entities/place-aliases.ndjson"),
        CatalogueProtocol.gazetteerAliases
      ),
      OwnedTable.rebuildable(Schema.Table("place_descriptions"), CatalogueProtocol.seed),
      OwnedTable.rebuildable(Schema.Table("place_footprints"), CatalogueProtocol.seed),
      OwnedTable.rebuildable(Schema.Table("place_links"), CatalogueProtocol.seed),
      OwnedTable.rebuildable(Schema.Table("place_names"), CatalogueProtocol.seed),
      OwnedTable.carried(Schema.Table("place_overrides"), CatalogueProtocol.overrides),
      OwnedTable.rebuildable(Schema.Table("place_relations"), CatalogueProtocol.seed),
      OwnedTable.carried(Schema.Table("place_removals"), CatalogueProtocol.removals),
      OwnedTable.rebuildable(Schema.Table("place_types"), CatalogueProtocol.seed),
      OwnedTable.rebuildable(Schema.Table("gazetteer_sources"), CatalogueProtocol.seed),
      OwnedTable.rebuildable(Schema.Table("land"), CatalogueProtocol.seed),
      OwnedTable.carried(Schema.Table("periods"), Kind.Period.entry),
      OwnedTable.local(
        Schema.Table("seed_versions"),
        OwnedTable.Reason("which seed versions this instance has loaded")
      ),
      OwnedTable.carried(Schema.Table("events"), Kind.Event.entry),
      OwnedTable.carried(Schema.Table("event_aliases"), Entry.Name("entities/event-aliases.ndjson")),
      OwnedTable.carried(Schema.Table("event_catalogue"), Entry.Name("entities/event-catalogue.ndjson")),
      OwnedTable.carried(Schema.Table("event_datings"), Kind.Event.entry),
      OwnedTable.carried(Schema.Table("event_edges"), Kind.Event.entry),
      OwnedTable.local(
        Schema.Table("event_import_parts"),
        OwnedTable.Reason("the progress of this instance's event catalogue imports")
      ),
      OwnedTable.carried(Schema.Table("event_link_candidates"), Entry.Name("entities/event-candidates.ndjson")),
      OwnedTable.carried(Schema.Table("event_link_checks"), Entry.Name("entities/event-checks.ndjson")),
      OwnedTable.carried(Schema.Table("event_participants"), Kind.Event.entry),
      OwnedTable.carried(Schema.Table("corrections"), Entry.Name("entities/corrections.ndjson")),
      OwnedTable.carried(Schema.Table("attestations"), Kind.Attestation.entry),
      OwnedTable.derived(Schema.Table("site_undated_build"), CatalogueProtocol.tiles),
      OwnedTable.derived(Schema.Table("site_undated_cells"), CatalogueProtocol.tiles),
      OwnedTable.derived(Schema.Table("map_changes"), CatalogueProtocol.tiles)
    ),
    carried = Vector(
      Entry(
        Entry.Name("entities/places.ndjson"),
        Some(Kind.Place),
        Some(Schema.Table("places")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(30)), Entry.Step(Entry.Stage.Rows, Entry.Rank(31))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/place-aliases.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(33))),
        Vector.empty
      ),
      auxiliary(CatalogueProtocol.overrides, Entry.Rank(34)),
      auxiliary(CatalogueProtocol.removals, Entry.Rank(35)),
      auxiliary(CatalogueProtocol.gazetteerAliases, Entry.Rank(36)),
      Entry(
        Entry.Name("entities/site-types.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(64))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/periods.ndjson"),
        Some(Kind.Period),
        Some(Schema.Table("periods")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(32))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/events.ndjson"),
        Some(Kind.Event),
        Some(Schema.Table("events")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(41)), Entry.Step(Entry.Stage.Rows, Entry.Rank(46))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/event-aliases.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(47))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/event-catalogue.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(60))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/corrections.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(63))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/attestations.ndjson"),
        Some(Kind.Attestation),
        Some(Schema.Table("attestations")),
        Vector(
          Entry.Step(Entry.Stage.AfterBlobs, Entry.Rank(101)),
          Entry.Step(Entry.Stage.AfterBlobs, Entry.Rank(103))
        ),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/event-candidates.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(61))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/event-checks.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(62))),
        Vector.empty
      )
    ),
    mergeRules = Vector(
      MergeRule(
        Kind.Place,
        Some(MergeRule.Label(Schema.Table("places"), Schema.Column("id"))),
        MergeRule.Referable.No,
        MergeRule.Planning.Active
      ),
      MergeRule(
        Kind.Period,
        Some(MergeRule.Label(Schema.Table("periods"), Schema.Column("id"))),
        MergeRule.Referable.No,
        MergeRule.Planning.Active
      ),
      MergeRule(
        Kind.Event,
        Some(MergeRule.Label(Schema.Table("events"), Schema.Column("id"))),
        MergeRule.Referable.Yes,
        MergeRule.Planning.Active
      ),
      MergeRule(Kind.Attestation, None, MergeRule.Referable.No, MergeRule.Planning.Active)
    ),
    caches = Vector(
      CacheSpec(
        Contribution.Cache.Name("map-tiles"),
        Contribution.Cache.Label("map tiles"),
        CacheSpec.Holding.InMemory,
        Vector(CacheSpec.Event.Restored)
      ),
      CacheSpec(
        Contribution.Cache.Name("undated-cells"),
        Contribution.Cache.Label("undated sites by cell"),
        CacheSpec.Holding.InTables(Vector(Schema.Table("site_undated_cells"), Schema.Table("site_undated_build"))),
        Vector.empty
      )
    ),
    checks = Vector(
      Rule(Rule.Name("place-kind"), Some(Rule.Fix(Rule.Rank(50), Rule.Selection.WhenNamed)), Rule.Order(28)),
      Rule(Rule.Name("place-grid-point"), Some(Rule.Fix(Rule.Rank(60), Rule.Selection.WhenNamed)), Rule.Order(29)),
      Rule(
        Rule.Name("place-imported-point-area"),
        Some(Rule.Fix(Rule.Rank(70), Rule.Selection.WhenNamed)),
        Rule.Order(30)
      ),
      Rule(Rule.Name("event-correction-conflict"), None, Rule.Order(33))
    ),
    figures = Vector(Figure.Noun("events"), Figure.Noun("places"), Figure.Noun("periods"), Figure.Noun("presets")),
    aliases = Vector(
      AliasFamily(
        AliasFamily.Noun("event"),
        AliasFamily.Word("id"),
        record = AliasFamily.Column(Schema.Table("events"), Schema.Column("id")),
        alias = AliasFamily.Column(Schema.Table("event_aliases"), Schema.Column("alias")),
        target = Schema.Column("event_id"),
        labels = Some(Kind.Event),
        order = AliasFamily.Order(2)
      ),
      AliasFamily(
        AliasFamily.Noun("place"),
        AliasFamily.Word("id"),
        record = AliasFamily.Column(Schema.Table("places"), Schema.Column("id")),
        alias = AliasFamily.Column(Schema.Table("place_aliases"), Schema.Column("alias")),
        target = Schema.Column("place_id"),
        labels = Some(Kind.Place),
        order = AliasFamily.Order(4)
      )
    )
  )
