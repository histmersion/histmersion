package com.histmersion
package server

import kernel.boundary.text.Show.shown
import server.data.Contributions
import util.storage.Location

import munit.FunSuite

final class DataOwnershipSuite extends FunSuite:
  private case class Row(
      id: String,
      answer: String,
      line: Int,
      sha256: String,
      owner: String,
      kind: String,
      binding: String,
      check: Option[String],
      execution: String
  )

  private def ledger: Vector[Row] = DataOracle
    .resource("m8/ownership.jsonl")
    .linesIterator
    .map { line =>
      val record = DataOracle.json(line)
      Row(
        id = DataOracle.text(record, "id"),
        answer = DataOracle.text(record, "answer"),
        line = DataOracle.field(record, "line").asNumber.flatMap(_.toInt).getOrElse(fail("invalid ownership line")),
        sha256 = DataOracle.text(record, "sha256"),
        owner = DataOracle.text(record, "owner"),
        kind = DataOracle.text(record, "kind"),
        binding = DataOracle.text(record, "binding"),
        check = DataOracle.field(record, "ownership_check").asString,
        execution = DataOracle.text(record, "execution")
      )
    }
    .toVector

  private def registry = Contributions.registry.fold(conflict => fail(conflict.toString), identity)

  private def tables: Map[String, String] = registry.tables.map((owner, table) => table.name.shown -> owner.shown).toMap

  private def line(row: Row): String = DataOracle.resource(row.answer).linesIterator.drop(row.line - 1).next()

  test("every original ownership line has one hash-bound ledger entry and no invented execution credit"):
    val names = Vector("registries/data.txt", "alias-tables.txt", "job-kinds.txt", "data-tree.txt")
    val rows = ledger
    val expected = names.flatMap(name =>
      DataOracle.resource(name).linesIterator.zipWithIndex.map((_, index) => s"$name:${index + 1}").toVector
    )
    assertEquals(rows.map(_.id), expected)
    assertEquals(rows.map(_.id).distinct.size, rows.size)
    rows.foreach { row =>
      assertEquals(row.sha256, DataOracle.digest(line(row) + "\n"), row.id)
      assertEquals(row.execution, "notYet", row.id)
      assertEquals(row.check.toSet.diff(Set("DataContributionsSuite")), Set.empty[String], row.id)
    }

  test("registry and alias ownership resolves through the production contributions"):
    val rows = ledger
    assertEquals(
      rows.filter(row => row.answer == "registries/data.txt" && row.kind == "owner").map(_.owner),
      registry.owners.map(_.shown)
    )
    rows.filter(_.kind == "alias-tables").foreach { row =>
      assertEquals(row.binding.split(',').toVector.map(tables.get), Vector(Some(row.owner), Some(row.owner)), row.id)
    }
    val records =
      registry.carried.flatMap((owner, entry) => entry.record.map(kind => kind.name.shown -> owner.shown)).toMap
    rows.filter(_.kind == "record-alias").foreach { row =>
      assertEquals(records.get(row.binding), Some(row.owner), row.id)
    }
    assertEquals(rows.count(_.kind == "record-alias"), records.size)

  test("all job kinds and their subjects belong to the jobs table without claiming their producers ran"):
    val rows = ledger.filter(_.answer == "job-kinds.txt")
    assertEquals(rows.count(_.kind == "job-kind"), 17)
    assertEquals(rows.count(_.kind == "job-subject"), 144)
    val owners = registry.owners.map(_.shown).toSet ++ Set("server", "util.basemap")
    rows.foreach { row =>
      assertEquals(tables.get("jobs"), Some(row.owner), row.id)
      assert(owners(row.binding), row.id)
      assertEquals(row.check, None, row.id)
    }

  test("the complete file tree includes original bytes, acquisition scratch, settings and logs"):
    val rows = ledger.filter(_.answer == "data-tree.txt")
    val stores = registry.stores.map((owner, store) => store.location.toString -> owner.shown).toMap
    val mechanisms = Map("UserConfig" -> "util.settings", "Logs" -> "util.log", "DataDirectory" -> "server")
    rows.foreach { row =>
      assert(Location.values.exists(_.toString == row.binding), row.id)
      assertEquals(stores.get(row.binding).orElse(mechanisms.get(row.binding)), Some(row.owner), row.id)
      assertEquals(row.check, None, row.id)
    }
    assertEquals(rows.size, 37)
    assertEquals(
      rows.map(_.owner).toSet,
      Set("library", "catalogue", "util.settings", "util.log", "server")
    )
    assertEquals(rows.takeRight(2).map(_.binding), Vector("IngestOriginals", "IngestOriginals"))
    assertEquals(rows.takeRight(2).map(_.owner), Vector("library", "library"))
