package com.histmersion
package domain.library.data

import util.data.backup.Backup
import util.data.checks.Rule
import util.data.diagnostics.Figure
import util.data.exchange.Entry
import util.data.exchange.Kind
import util.data.exchange.MergeRule
import util.data.maintenance.CacheSpec
import util.data.maintenance.Task
import util.data.mirror.Export
import util.data.registry.{AliasFamily, Contribution, OwnedTable}
import util.database.Schema
import util.storage.Location

object LibraryProtocol:
  def notes: Export = Export(Export.Name("sources"), Export.Placement.InDirectory(Export.Directory("sources")))

  def contribution: Contribution = Contribution(
    owner = Contribution.Owner("library"),
    stores = Vector(
      Contribution.Store(
        Location.IngestOriginals,
        Contribution.Store.Name("originals"),
        Contribution.Store.Label("stored originals (uploads)"),
        Contribution.Store.Group("corpus"),
        None,
        Vector.empty,
        Vector.empty
      ),
      Contribution.Store(
        Location.Spool,
        Contribution.Store.Name("acquire-spool"),
        Contribution.Store.Label("acquisition scratch"),
        Contribution.Store.Group("corpus"),
        None,
        Vector.empty,
        Vector.empty
      ),
      Contribution.Store(
        Location.CorpusFolder,
        Contribution.Store.Name("corpus"),
        Contribution.Store.Label("corpus folder (seed)"),
        Contribution.Store.Group("corpus"),
        None,
        Vector.empty,
        Vector.empty
      )
    ),
    tables = Vector(
      OwnedTable.carried(Schema.Table("sources"), Kind.Source.entry),
      OwnedTable.carried(Schema.Table("source_aliases"), Entry.Name("entities/aliases.ndjson")),
      OwnedTable.rebuildable(
        Schema.Table("source_candidates"),
        OwnedTable.Reason(
          "candidates the upstream indexes offered; discovery from the carried sources finds them again"
        )
      ),
      OwnedTable.derived(
        Schema.Table("source_chunks"),
        OwnedTable.Reason("cut again from each written source's body by the import's derived step")
      ),
      OwnedTable.carried(Schema.Table("source_identifiers"), Kind.Source.entry),
      OwnedTable.carried(Schema.Table("findings"), Kind.Finding.entry),
      OwnedTable.derived(
        Schema.Table("finding_places"),
        OwnedTable.Reason("each finding's places, resolved again against the gazetteer held here")
      ),
      OwnedTable.carried(Schema.Table("edges"), Entry.Name("entities/edges.ndjson")),
      OwnedTable.carried(Schema.Table("unresolved_edges"), Entry.Name("entities/unresolved-edges.ndjson")),
      OwnedTable.carried(Schema.Table("assessments"), Entry.Name("entities/assessments.ndjson")),
      OwnedTable.rebuildable(
        Schema.Table("retraction_watch"),
        OwnedTable.Reason("the Retraction Watch mirror, downloaded again")
      ),
      OwnedTable.local(
        Schema.Table("candidate_watches"),
        OwnedTable.Reason("the progress marks of this instance's discovery runs per goal")
      ),
      OwnedTable.local(
        Schema.Table("acquire_attempts"),
        OwnedTable.Reason("this instance's own fetch attempts and their outcomes")
      ),
      OwnedTable.local(
        Schema.Table("upstream_quota"),
        OwnedTable.Reason("this instance's use of the upstream services' quotas")
      ),
      OwnedTable.derived(
        Schema.Table("source_places"),
        OwnedTable.Reason("sources by placed finding, a cache rebuilt from findings")
      ),
      OwnedTable.derived(
        Schema.Table("source_place_labels"),
        OwnedTable.Reason("sources by placed finding, a cache rebuilt from findings")
      )
    ),
    backup = Backup.Share(
      Vector.empty,
      Vector(Backup.Share.Guarded(Schema.Table("sources"), Figure.Noun("source"))),
      Vector(Schema.Table("source_places"), Schema.Table("source_place_labels"))
    ),
    carried = Vector(
      Entry(
        Entry.Name("entities/sources.ndjson"),
        Some(Kind.Source),
        Some(Schema.Table("sources")),
        Vector(
          Entry.Step(Entry.Stage.Rows, Entry.Rank(10)),
          Entry.Step(Entry.Stage.AfterBlobs, Entry.Rank(100)),
          Entry.Step(Entry.Stage.Derived, Entry.Rank(200))
        ),
        Vector(Entry.Blob.Body, Entry.Blob.Original)
      ),
      Entry(
        Entry.Name("entities/findings.ndjson"),
        Some(Kind.Finding),
        Some(Schema.Table("findings")),
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(23))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/edges.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(20))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/unresolved-edges.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(21))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/assessments.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(24))),
        Vector.empty
      ),
      Entry(
        Entry.Name("entities/aliases.ndjson"),
        None,
        None,
        Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(22))),
        Vector.empty
      )
    ),
    mergeRules = Vector(
      MergeRule(
        Kind.Source,
        Some(MergeRule.Label(Schema.Table("sources"), Schema.Column("citekey"))),
        MergeRule.Referable.Yes,
        MergeRule.Planning.Active
      ),
      MergeRule(
        Kind.Finding,
        Some(MergeRule.Label(Schema.Table("findings"), Schema.Column("id"))),
        MergeRule.Referable.No,
        MergeRule.Planning.Active
      )
    ),
    mirror = Vector(notes),
    caches = Vector(
      CacheSpec(
        Contribution.Cache.Name("source-places"),
        Contribution.Cache.Label("sources by placed finding"),
        CacheSpec.Holding.InTables(Vector(Schema.Table("source_places"), Schema.Table("source_place_labels"))),
        Vector(CacheSpec.Event.Restored)
      )
    ),
    tasks = Vector(Task(Task.Name("reindex"))),
    checks = Vector(
      Rule(Rule.Name("dangling-edges"), None, Rule.Order(0)),
      Rule(
        Rule.Name("unresolved-short-citekeys"),
        Some(Rule.Fix(Rule.Rank(10), Rule.Selection.EveryFix)),
        Rule.Order(1)
      ),
      Rule(Rule.Name("no-findings"), None, Rule.Order(2)),
      Rule(Rule.Name("no-period"), None, Rule.Order(3)),
      Rule(Rule.Name("no-regions"), None, Rule.Order(4)),
      Rule(Rule.Name("empty-summary"), None, Rule.Order(5)),
      Rule(Rule.Name("unassessed-status"), None, Rule.Order(6)),
      Rule(Rule.Name("duplicate-doi"), None, Rule.Order(7)),
      Rule(Rule.Name("duplicate-sha256"), None, Rule.Order(8)),
      Rule(Rule.Name("orphan-sources"), None, Rule.Order(9)),
      Rule(Rule.Name("stale-chunks"), Some(Rule.Fix(Rule.Rank(20), Rule.Selection.EveryFix)), Rule.Order(10)),
      Rule(Rule.Name("undated-findings"), None, Rule.Order(11)),
      Rule(Rule.Name("unlocated-findings"), None, Rule.Order(12)),
      Rule(Rule.Name("legacy-figure-links"), None, Rule.Order(13)),
      Rule(Rule.Name("non-canonical-tag"), None, Rule.Order(15)),
      Rule(Rule.Name("missing-year"), None, Rule.Order(16)),
      Rule(Rule.Name("year-citekey-mismatch"), None, Rule.Order(17)),
      Rule(Rule.Name("author-pipe"), None, Rule.Order(18)),
      Rule(Rule.Name("superseded-without-edge"), None, Rule.Order(23)),
      Rule(Rule.Name("note-markdown"), None, Rule.Order(25)),
      Rule(Rule.Name("finding-geocode"), Some(Rule.Fix(Rule.Rank(30), Rule.Selection.WhenNamed)), Rule.Order(26)),
      Rule(Rule.Name("finding-unplaced"), Some(Rule.Fix(Rule.Rank(40), Rule.Selection.WhenNamed)), Rule.Order(27)),
      Rule(Rule.Name("finding-placeholder"), None, Rule.Order(31)),
      Rule(
        Rule.Name("source-places-current"),
        Some(Rule.Fix(Rule.Rank(90), Rule.Selection.EveryFix)),
        Rule.Order(34)
      )
    ),
    figures = Vector(Figure.Noun("sources"), Figure.Noun("findings")),
    aliases = Vector(
      AliasFamily(
        AliasFamily.Noun("source"),
        AliasFamily.Word("citekey"),
        record = AliasFamily.Column(Schema.Table("sources"), Schema.Column("citekey")),
        alias = AliasFamily.Column(Schema.Table("source_aliases"), Schema.Column("alias")),
        target = Schema.Column("citekey"),
        labels = None,
        order = AliasFamily.Order(0)
      )
    )
  )
