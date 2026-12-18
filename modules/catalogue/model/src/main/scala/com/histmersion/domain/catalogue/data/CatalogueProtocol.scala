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
  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("catalogue"),
    stores = CatalogueData.contribution.stores,
    tables = Vector(
      OwnedTable(Schema.Table("places")),
      OwnedTable(Schema.Table("place_aliases")),
      OwnedTable(Schema.Table("place_descriptions")),
      OwnedTable(Schema.Table("place_footprints")),
      OwnedTable(Schema.Table("place_links")),
      OwnedTable(Schema.Table("place_names")),
      OwnedTable(Schema.Table("place_overrides")),
      OwnedTable(Schema.Table("place_relations")),
      OwnedTable(Schema.Table("place_removals")),
      OwnedTable(Schema.Table("place_types")),
      OwnedTable(Schema.Table("gazetteer_sources")),
      OwnedTable(Schema.Table("land")),
      OwnedTable(Schema.Table("periods")),
      OwnedTable(Schema.Table("seed_versions")),
      OwnedTable(Schema.Table("events")),
      OwnedTable(Schema.Table("event_aliases")),
      OwnedTable(Schema.Table("event_catalogue")),
      OwnedTable(Schema.Table("event_datings")),
      OwnedTable(Schema.Table("event_edges")),
      OwnedTable(Schema.Table("event_import_parts")),
      OwnedTable(Schema.Table("event_link_candidates")),
      OwnedTable(Schema.Table("event_link_checks")),
      OwnedTable(Schema.Table("event_participants")),
      OwnedTable(Schema.Table("corrections")),
      OwnedTable(Schema.Table("attestations")),
      OwnedTable(Schema.Table("site_undated_build")),
      OwnedTable(Schema.Table("site_undated_cells")),
      OwnedTable(Schema.Table("map_changes"))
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
