package com.histmersion
package server

import kernel.boundary.text.Show.shown
import server.data.Contributions
import util.data.checks.Rule
import util.data.exchange.{Entry, Kind, MergeRule}
import util.data.maintenance.CacheSpec
import util.data.mirror.Export
import util.data.registry.{AliasFamily, Contribution, Registry}

import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

final class DataContributionsSuite extends FunSuite:
  private def resource(name: String): String =
    val stream = getClass.getResourceAsStream(name)
    try String(stream.readAllBytes(), UTF_8)
    finally stream.close()

  private def registry: Registry = Contributions.registry.fold(conflict => fail(conflict.toString), identity)

  private def stage(value: Entry.Stage): String = value match
    case Entry.Stage.Rows       => "Rows"
    case Entry.Stage.AfterBlobs => "AfterBlobs"
    case Entry.Stage.Derived    => "Derived"

  private def label(rule: MergeRule): String = rule.label.fold("-") { value =>
    val selected = value.projection match
      case MergeRule.Projection.Whole          => value.column.shown
      case MergeRule.Projection.Prefix(length) => s"left(${value.column.shown}, ${length.shown})"
    s"SELECT $selected FROM ${value.table.shown} WHERE uid = l.local_uid"
  }

  private def cache(value: CacheSpec): String =
    val holding = value.holding match
      case CacheSpec.Holding.InMemory            => "InMemory"
      case CacheSpec.Holding.InTables(tables)    => "InTables(List(" + tables.map(_.shown).mkString(", ") + "))"
      case CacheSpec.Holding.InStore(place, key) => s"InStore(${place.toString},${key.shown})"
    s"  cache\t${value.name.shown}\t${value.label.shown}\t$holding\tstale=${value.stale.mkString(",")}"

  private def contribution(value: Contribution): Vector[String] =
    val backup = value.backup
    Vector(
      "owner " + value.owner.shown,
      "  tables\t" + value.tables.map(_.name.shown).mkString(","),
      "  stores\t" + value.stores.map(_.location.toString).mkString(","),
      "  backup\tstores=" + backup.stores.mkString(",") + " guarded=" +
        backup.guarded.map(guard => s"${guard.table.shown}:${guard.noun.shown}").mkString(",")
    ) ++ value.carried.map(entry =>
      s"  carried\t${entry.name.shown}\trecord=${entry.record.fold("-")(_.name.shown)}" +
        s"\ttable=${entry.table.fold("-")(_.shown)}\tsteps=" +
        entry.steps.map(step => s"${stage(step.stage)}@${step.rank.shown}").mkString(",")
    ) ++ value.mergeRules.map(rule =>
      s"  merge\t${rule.kind.name.shown}\tlabel=${label(rule)}" +
        s"\treferable=${rule.referable == MergeRule.Referable.Yes}\tplanning=${rule.planning == MergeRule.Planning.Active}"
    ) ++ value.mirror.map { document =>
      val placement = document.placement match
        case Export.Placement.InDirectory(directory) => s"InDirectory(${directory.shown})"
        case Export.Placement.ByType                 => "ByType"
      s"  mirror\t${document.name.shown}\t$placement"
    } ++ registry.caches.collect { case (owner, spec) if owner == value.owner => cache(spec) } ++
      value.tasks.map(task => s"  task\t${task.name.shown}") ++
      value.checks.map(rule => s"  check\t${rule.name.shown}\tfix=${rule.fix.nonEmpty}")

  private def sourcePlacesTables: String = ",source_places,source_place_labels"
  private def sourcePlacesCache: String =
    "  cache\tsource-places\tsources by placed finding\tInTables(List(source_places, source_place_labels))\tstale=Restored"
  private def sourcePlacesCheck: String = "  check\tsource-places-current\tfix=true"
  private def sourcePlacesRule: String = ",source-places-current"
  private def cooldownTable: String = ",model_cooldowns"

  private def completeBundleEntries: Set[String] = Set(
    "  carried\tentities/article-reviews.ndjson\trecord=-\ttable=-\tsteps=Rows@46",
    "  carried\tentities/pictures.ndjson\trecord=-\ttable=-\tsteps=Rows@53",
    "  carried\tentities/media-links.ndjson\trecord=-\ttable=-\tsteps=Rows@54",
    "  carried\tentities/place-overrides.ndjson\trecord=-\ttable=-\tsteps=Rows@34",
    "  carried\tentities/place-removals.ndjson\trecord=-\ttable=-\tsteps=Rows@35",
    "  carried\tentities/gazetteer-aliases.ndjson\trecord=-\ttable=-\tsteps=Rows@36",
    "  carried\tentities/notes.ndjson\trecord=-\ttable=notes\tsteps=AfterBlobs@110",
    "  carried\tentities/bookmarks.ndjson\trecord=-\ttable=bookmarks\tsteps=AfterBlobs@111",
    "  carried\tentities/read-marks.ndjson\trecord=-\ttable=read_marks\tsteps=AfterBlobs@112"
  )

  test("next's bundle adds reviews, pictures, place corrections and personal marks to master's entries"):
    val lines = registry.contributions.flatMap(contribution)
    completeBundleEntries.foreach(entry => assert(lines.contains(entry), lines.mkString("\n")))

  private def asMasterHadIt(lines: Vector[String]): Vector[String] =
    lines
      .filterNot(line => line == sourcePlacesCache || line == sourcePlacesCheck || completeBundleEntries(line))
      .map(line =>
        if line.startsWith("  tables\tsources,") then line.stripSuffix(sourcePlacesTables)
        else if line.startsWith("  tables\tagent_allowances,") then line.stripSuffix(cooldownTable)
        else if line.startsWith("lint report\t") || line.startsWith("lint fixes\t") then
          line.stripSuffix(sourcePlacesRule)
        else line
      )

  test("the library's derived source_places tables are its one intended addition to master's registry"):
    val lines = registry.contributions.flatMap(contribution)
    assert(lines.exists(_.endsWith(sourcePlacesTables)), lines.mkString("\n"))
    assert(lines.contains(sourcePlacesCache), lines.mkString("\n"))
    assert(lines.contains(sourcePlacesCheck), lines.mkString("\n"))
    assertEquals(
      registry.fixes(registry.checks.map(_._2.name)).map(_._2.name.shown).lastOption,
      Some("source-places-current")
    )

  test("the automation's remembered model cool-downs are its one intended addition to master's registry"):
    val lines = registry.contributions.flatMap(contribution)
    assert(
      lines.exists(line => line.startsWith("  tables\tagent_allowances,") && line.endsWith(cooldownTable)),
      lines.mkString("\n")
    )

  test("every owner, table, entry, stage, rank, cache, check and task matches the unchanged master registry"):
    val original = resource("/oracle/registries/data.txt")
    val actual = asMasterHadIt(
      registry.contributions.flatMap(contribution) ++ Vector(
        "lint report\t" + registry
          .reports(Vector.empty)
          .fold(conflict => fail(conflict.toString), identity)
          .map(_._2.name.shown)
          .mkString(","),
        "lint fixes\t" + registry.fixes(registry.checks.map(_._2.name)).map(_._2.name.shown).mkString(",")
      ) ++ registry.aliases.map((_, alias) => s"alias kind\t${alias.noun.shown}\t${alias.word.shown}")
    )
    assertNoDiff(actual.mkString("\n"), original.stripSuffix("\n"))
    DataOracle.steps.filter(_.answer == "registries/data.txt").foreach { step =>
      assertEquals(DataOracle.replay(step)(actual(step.line - 1) + "\n"), Right(actual(step.line - 1) + "\n"), step.id)
    }

  test("every alias table, its wording and the alias kind each bundle record is labelled by match master's"):
    def column(value: AliasFamily.Column): String = s"${value.table.shown}.${value.name.shown}"
    val tables = registry.aliases.flatMap((_, alias) =>
      Vector(
        s"${alias.noun.shown}\t${alias.word.shown}\t${column(alias.record)}\t" +
          s"${alias.alias.table.shown}.${alias.alias.name.shown} -> ${alias.target.shown}",
        s"  rule\t${alias.rule.shown}",
        s"  followed\t${alias.followed(asked = AliasFamily.Label("old_one"), now = AliasFamily.Label("new_one")).fold("-")(_.shown)}"
      )
    )
    val bundles =
      Kind.values.toVector.map(kind => s"bundle ${kind.name.shown}\t${registry.aliasOf(kind).fold("-")(_.noun.shown)}")
    val steps = DataOracle.steps.filter(_.answer == "alias-tables.txt")
    val rendered = tables ++ bundles
    assertEquals(steps.size, rendered.size)
    steps
      .zip(rendered)
      .foreach((step, line) => assertEquals(DataOracle.replay(step)(line + "\n"), Right(line + "\n"), step.id))

  test("an alias family adds no note when a record is asked for by its own label"):
    registry.aliases.foreach((_, alias) =>
      assertEquals(alias.followed(asked = AliasFamily.Label("same"), now = AliasFamily.Label("same")), None)
    )

  test("report selection preserves requested order and refuses unknowns while repairs retain EveryFix"):
    val selected = Vector(Rule.Name("article-markdown"), Rule.Name("place-kind"), Rule.Name("article-markdown"))
    assertEquals(registry.reports(selected).map(_.map(_._2.name)), Right(selected.distinct))
    assertEquals(
      registry.reports(Vector(Rule.Name("unknown"))),
      Left(Registry.Conflict.UnknownCheck(Rule.Name("unknown")))
    )
    assertEquals(
      registry.fixes(Vector(Rule.Name("unknown"))).map(_._2.name),
      Vector(Rule.Name("unresolved-short-citekeys"), Rule.Name("stale-chunks"), Rule.Name("source-places-current"))
    )
    assertEquals(
      registry.fixes(Vector(Rule.Name("article-critique-pairing"))).map(_._2.name),
      Vector(
        Rule.Name("unresolved-short-citekeys"),
        Rule.Name("stale-chunks"),
        Rule.Name("article-critique-pairing"),
        Rule.Name("source-places-current")
      )
    )

  test("blob capabilities, guarded restore counts and excluded log rows are retained"):
    val blobs = registry.carried.filter(_._2.blobs.nonEmpty).map((owner, entry) => owner.shown -> entry.blobs)
    assertEquals(
      blobs,
      Vector(
        "media" -> Vector(Entry.Blob.Asset),
        "media" -> Vector(Entry.Blob.Asset),
        "library" -> Vector(Entry.Blob.Body, Entry.Blob.Original)
      )
    )
    assertEquals(registry.backups.flatMap(_._2.guarded).map(_.table.shown), Vector("sources"))
    assertEquals(
      registry.backups.flatMap(_._2.rowsLeftOut).map(_.shown),
      Vector("source_places", "source_place_labels", "log_events", "log_writes", "log_counts")
    )
    assertEquals(registry.carried.flatMap(_._2.record).toSet, Kind.values.toSet)
    assertEquals(registry.carried.size, 35)
    assertEquals(
      registry.figures.map((owner, noun) => owner.shown -> noun.shown),
      Vector(
        "catalogue" -> "events",
        "catalogue" -> "places",
        "catalogue" -> "periods",
        "catalogue" -> "presets",
        "library" -> "sources",
        "library" -> "findings",
        "research" -> "articles"
      )
    )

  test("every adopted application table has exactly one contributor and no invented table is registered"):
    val scripts = resource("/db/migration/index.txt").linesIterator.filter(_.endsWith(".sql")).toVector
    val changes = "(?i)(CREATE|DROP)\\s+TABLE\\s+(?:IF\\s+(?:NOT\\s+)?EXISTS\\s+)?(?:public\\.)?([a-z_]+)".r
    val tables = scripts
      .flatMap(name =>
        changes
          .findAllMatchIn(resource("/db/migration/" + name))
          .map(change =>
            Option(change.group(1)).getOrElse(fail("missing schema action")).toUpperCase(Locale.ROOT) ->
              Option(change.group(2)).getOrElse(fail("missing schema table"))
          )
      )
      .foldLeft(Set.empty[String]) { case (known, (action, table)) =>
        if action == "CREATE" then known + table else known - table
      }
    val claimed = registry.tables.map(_._2.name.shown)
    assertEquals(claimed.distinct.size, claimed.size)
    assertEquals(claimed.toSet, tables ++ Set("flyway_schema_history", "spatial_ref_sys"))

  test("alias-table ownership and carried entries retain the original five alias families"):
    val expectedOwners = Map(
      "source" -> "library",
      "article" -> "research",
      "event" -> "catalogue",
      "goal" -> "automation",
      "place" -> "catalogue"
    )
    val aliases = resource("/oracle/alias-tables.txt").linesIterator
      .filter(line => !line.startsWith(" ") && !line.startsWith("bundle "))
      .toVector
    assertEquals(aliases.size, 5)
    aliases.foreach { line =>
      val fields = line.split("\t").toVector
      val owner = expectedOwners.getOrElse(fields.head, fail("unknown alias family"))
      val primary = fields(2).takeWhile(_ != '.')
      val alias = fields(3).takeWhile(_ != '.')
      val claims = registry.tables.filter(_._1.shown == owner).map(_._2.name.shown)
      assert(claims.contains(primary))
      assert(claims.contains(alias))
      assert(registry.carried.exists { (registeredOwner, entry) =>
        registeredOwner.shown == owner && entry.name.shown.contains("aliases.ndjson")
      })
      assertEquals(registry.aliases.find(_._2.noun.shown == fields.head).map(_._1.shown), Some(owner))
    }
