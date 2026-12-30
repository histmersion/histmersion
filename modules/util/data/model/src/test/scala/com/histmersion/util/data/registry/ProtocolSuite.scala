package com.histmersion
package util.data.registry

import util.data.backup.Backup
import util.data.checks.Rule
import util.data.diagnostics.Figure
import util.data.exchange.{Entry, Kind, MergeRule}
import util.data.maintenance.{CacheSpec, Task}
import util.data.mirror.Export
import util.database.Schema

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class ProtocolSuite extends FunSuite:
  private def source: Contribution = Contribution(
    owner = Contribution.Owner("library"),
    stores = Vector.empty,
    tables = Vector(OwnedTable.carried(Schema.Table("sources"))),
    backup = Backup.Share(
      stores = Vector.empty,
      guarded = Vector(Backup.Share.Guarded(table = Schema.Table("sources"), noun = Figure.Noun("source"))),
      rowsLeftOut = Vector.empty
    ),
    carried = Vector(
      Entry(
        name = Kind.Source.entry,
        record = Some(Kind.Source),
        table = Some(Schema.Table("sources")),
        steps = Vector(Entry.Step(Entry.Stage.Derived, Entry.Rank(200)), Entry.Step(Entry.Stage.Rows, Entry.Rank(10))),
        blobs = Vector(Entry.Blob.Body, Entry.Blob.Original)
      )
    ),
    mergeRules = Vector(
      MergeRule(
        kind = Kind.Source,
        label = Some(MergeRule.Label(table = Schema.Table("sources"), column = Schema.Column("citekey"))),
        referable = MergeRule.Referable.Yes,
        planning = MergeRule.Planning.Active
      )
    ),
    mirror = Vector(Export(Export.Name("sources"), Export.Placement.InDirectory(Export.Directory("sources")))),
    caches = Vector(
      CacheSpec(
        name = Contribution.Cache.Name("storage"),
        label = Contribution.Cache.Label("storage figures"),
        holding = CacheSpec.Holding.InMemory,
        stale = Vector(CacheSpec.Event.Expired)
      )
    ),
    tasks = Vector(Task(Task.Name("reindex"))),
    checks = Vector(
      Rule(Rule.Name("stale-chunks"), Some(Rule.Fix(Rule.Rank(20), Rule.Selection.EveryFix)))
    ),
    figures = Vector(Figure.Noun("sources"))
  )

  private def registered(values: Vector[Contribution]): Registry =
    Registry.from(values).getOrElse(fail("registration refused"))

  test("all registered protocol families retain their owner and values"):
    val value = source
    val registry = registered(Vector(value))
    assertEquals(registry.owners, Vector(value.owner))
    assertEquals(registry.ownerOf(Schema.Table("sources")), Some(value.owner))
    assertEquals(registry.ownerOf(Schema.Table("missing")), None)
    assertEquals(registry.tables.map(_._2), value.tables)
    assertEquals(registry.backups.map(_._2), Vector(value.backup))
    assertEquals(registry.carried.map(_._2), value.carried)
    assertEquals(registry.mergeRules.map(_._2), value.mergeRules)
    assertEquals(registry.mirror.map(_._2), value.mirror)
    assertEquals(registry.caches.map(_._2), value.caches)
    assertEquals(registry.checks.map(_._2), value.checks)
    assertEquals(registry.tasks.map(_._2), value.tasks)
    assertEquals(registry.figures.map(_._2), value.figures)
    assertEquals(registry.task(Task.Name("reindex")), value.tasks.headOption.map(value.owner -> _))
    assertEquals(registry.task(Task.Name("unknown")), None)
    assertEquals(registry.importSteps.map(_.step.stage), Vector(Entry.Stage.Rows, Entry.Stage.Derived))

  test("duplicate tables, carried entries, checks and tasks are refused independently"):
    def second: Contribution = Contribution(owner = Contribution.Owner("research"), stores = Vector.empty)
    assertEquals(
      Registry.from(Vector(source, second.modify(_.tables).setTo(source.tables))),
      Left(Registry.Conflict.DuplicateTable(Schema.Table("sources")))
    )
    assertEquals(
      Registry.from(Vector(source, second.modify(_.carried).setTo(source.carried))),
      Left(Registry.Conflict.DuplicateEntry(Kind.Source.entry))
    )
    assertEquals(
      Registry.from(Vector(source, second.modify(_.checks).setTo(source.checks))),
      Left(Registry.Conflict.DuplicateCheck(Rule.Name("stale-chunks")))
    )
    assertEquals(
      Registry.from(Vector(source, second.modify(_.tasks).setTo(source.tasks))),
      Left(Registry.Conflict.DuplicateTask(Task.Name("reindex")))
    )

  test("a contribution cannot use another owner's table for backup, records or labels"):
    val value = source.modify(_.tables).setTo(Vector.empty)
    assertEquals(
      Registry.from(Vector(value)),
      Left(Registry.Conflict.ForeignTable(owner = value.owner, table = Schema.Table("sources")))
    )

  test("a table cache cannot claim state owned by another contribution"):
    val value = source
      .modify(_.caches)
      .setTo(source.caches.map(_.modify(_.holding).setTo(CacheSpec.Holding.InTables(Vector(Schema.Table("jobs"))))))
    assertEquals(
      Registry.from(Vector(value)),
      Left(Registry.Conflict.ForeignTable(owner = value.owner, table = Schema.Table("jobs")))
    )

  test("duplicate merge, mirror, figure and record registrations refuse rather than shadow"):
    val second = Contribution(owner = Contribution.Owner("research"), stores = Vector.empty)
    assertEquals(
      Registry.from(Vector(source, second.modify(_.mergeRules).setTo(source.mergeRules))),
      Left(Registry.Conflict.DuplicateMergeRule(Kind.Source))
    )
    assertEquals(
      Registry.from(Vector(source, second.modify(_.mirror).setTo(source.mirror))),
      Left(Registry.Conflict.DuplicateMirror(Export.Name("sources")))
    )
    assertEquals(
      Registry.from(Vector(source, second.modify(_.figures).setTo(source.figures))),
      Left(Registry.Conflict.DuplicateFigure(Figure.Noun("sources")))
    )
    val repeated = source.carried.map(_.modify(_.name).setTo(Entry.Name("entities/repeated.ndjson")))
    assertEquals(
      Registry.from(Vector(source, second.modify(_.carried).setTo(repeated))),
      Left(Registry.Conflict.DuplicateRecord(Kind.Source))
    )

  test("alias families are ordered across owners, find a labelled kind and refuse duplicates or foreign tables"):
    val place = AliasFamily(
      AliasFamily.Noun("place"),
      AliasFamily.Word("id"),
      record = AliasFamily.Column(Schema.Table("places"), Schema.Column("id")),
      alias = AliasFamily.Column(Schema.Table("place_aliases"), Schema.Column("alias")),
      target = Schema.Column("place_id"),
      labels = Some(Kind.Place),
      order = AliasFamily.Order(4)
    )
    val event = AliasFamily(
      AliasFamily.Noun("event"),
      AliasFamily.Word("id"),
      record = AliasFamily.Column(Schema.Table("events"), Schema.Column("id")),
      alias = AliasFamily.Column(Schema.Table("event_aliases"), Schema.Column("alias")),
      target = Schema.Column("event_id"),
      labels = Some(Kind.Event),
      order = AliasFamily.Order(2)
    )
    val catalogue = Contribution(
      owner = Contribution.Owner("catalogue"),
      stores = Vector.empty,
      tables = Vector(
        OwnedTable.carried(Schema.Table("places")),
        OwnedTable.carried(Schema.Table("place_aliases")),
        OwnedTable.carried(Schema.Table("events")),
        OwnedTable.carried(Schema.Table("event_aliases"))
      ),
      aliases = Vector(place, event)
    )
    val registry = registered(Vector(source, catalogue))
    assertEquals(registry.aliases.map(_._2.noun), Vector(AliasFamily.Noun("event"), AliasFamily.Noun("place")))
    assertEquals(registry.aliasOf(Kind.Place), Some(place))
    assertEquals(registry.aliasOf(Kind.Source), None)
    val second = Contribution(owner = Contribution.Owner("research"), stores = Vector.empty)
    assertEquals(
      Registry.from(
        Vector(catalogue, second.modify(_.aliases).setTo(Vector(place.modify(_.order).setTo(AliasFamily.Order(9)))))
      ),
      Left(Registry.Conflict.DuplicateAliasFamily(AliasFamily.Noun("place")))
    )
    assertEquals(
      Registry.from(
        Vector(catalogue.modify(_.aliases).setTo(Vector(place, event.modify(_.labels).setTo(Some(Kind.Place)))))
      ),
      Left(Registry.Conflict.DuplicateFamilyLabel(Kind.Place))
    )
    assertEquals(
      Registry.from(Vector(catalogue.modify(_.tables).setTo(Vector.empty).modify(_.aliases).setTo(Vector(place)))),
      Left(Registry.Conflict.ForeignTable(Contribution.Owner("catalogue"), Schema.Table("places")))
    )

  test("an alias family words its rule and the note a followed alias leaves by its noun and word"):
    val goal = AliasFamily(
      AliasFamily.Noun("goal"),
      AliasFamily.Word("slug"),
      record = AliasFamily.Column(Schema.Table("goals"), Schema.Column("slug")),
      alias = AliasFamily.Column(Schema.Table("goal_aliases"), Schema.Column("alias")),
      target = Schema.Column("goal_slug"),
      labels = Some(Kind.Goal),
      order = AliasFamily.Order(3)
    )
    assertEquals(
      goal.rule,
      AliasFamily.Rule(
        "The old slug stays an alias: every read and every write that names it (put, patch, delete, rename, a " +
          "reference) goes to the record under its new slug, and the answer names the new slug."
      )
    )
    assertEquals(
      goal.followed(asked = AliasFamily.Label("zz_old"), now = AliasFamily.Label("zz_new")),
      Some(AliasFamily.Note("_`zz_old` is an old slug of this goal — it went to `zz_new`._"))
    )
    assertEquals(goal.followed(asked = AliasFamily.Label("zz_new"), now = AliasFamily.Label("zz_new")), None)

  test("an import stage and rank cannot be registered twice for the same entry"):
    val step = Entry.Step(Entry.Stage.Rows, Entry.Rank(10))
    val value = source.modify(_.carried).setTo(source.carried.map(_.modify(_.steps).setTo(Vector(step, step))))
    assertEquals(
      Registry.from(Vector(value)),
      Left(Registry.Conflict.DuplicateImportStep(entry = Kind.Source.entry, step = step))
    )

  test("record entries need their canonical name, owned table and at least one import step"):
    val wrongName = source
      .modify(_.carried)
      .setTo(
        source.carried.map(_.modify(_.name).setTo(Entry.Name("entities/wrong.ndjson")))
      )
    assertEquals(
      Registry.from(Vector(wrongName)),
      Left(Registry.Conflict.MismatchedRecordEntry(Kind.Source, Entry.Name("entities/wrong.ndjson")))
    )
    val noTable = source.modify(_.carried).setTo(source.carried.map(_.modify(_.table).setTo(None)))
    assertEquals(Registry.from(Vector(noTable)), Left(Registry.Conflict.MissingRecordTable(Kind.Source.entry)))
    val noSteps = source.modify(_.carried).setTo(source.carried.map(_.modify(_.steps).setTo(Vector.empty)))
    assertEquals(Registry.from(Vector(noSteps)), Left(Registry.Conflict.MissingImportSteps(Kind.Source.entry)))

  test("code-point ordering differs from UTF-16 at supplementary Unicode and retains all distinct names"):
    val values = Vector(
      Entry.Name("entities/𐀀.ndjson"),
      Entry.Name("entities/é.ndjson"),
      Entry.Name("entities/a.ndjson"),
      Entry.Name("entities/!.ndjson"),
      Entry.Name("entities/\uE000.ndjson"),
      Entry.Name("entities/A.ndjson")
    )
    val expected = Vector(values(3), values(5), values(2), values(1), values(4), values(0))
    assertEquals(values.sorted(using Entry.Name.codepoint), expected)
    assertEquals(values.reverse.sorted(using Entry.Name.codepoint), expected)

  test("the twelve record kinds have distinct canonical names and entries"):
    val kinds = Kind.values.toVector
    assertEquals(kinds.map(_.name).distinct.size, kinds.size)
    assertEquals(kinds.map(_.entry).distinct.size, kinds.size)
    assertEquals(Figure.Count.size(kinds), Figure.Count(12L))
