package com.histmersion
package server

import munit.FunSuite

final class ResearchHandoffSuite extends FunSuite:
  private def rows(name: String): Vector[Vector[String]] =
    ResearchOracle.resource(name).linesIterator.drop(1).map(_.split("\t", -1).toVector).toVector

  test("R17 names every M8 section and receiving slice; only M8's own replay ledger credits one as same"):
    val handed = rows("r17-m8-handoff.tsv")
    val expected = ResearchOracle.ledger.filter(_.owner == "M8")
    assertEquals(handed.size, 176)
    assertEquals(
      handed.map(_.take(4)),
      expected.map(entry => Vector(entry.block.file, entry.block.line.toString, entry.block.heading, entry.kind))
    )
    assertEquals(handed.map(_.take(2)).distinct.size, handed.size)
    val slices = Set("S4", "S5c", "S6", "S7", "S8", "S9", "S10", "S11")
    handed.foreach { fields =>
      assertEquals(fields.size, 6)
      assert(fields(4).split('+').forall(slices))
      assertEquals(fields(5), "notYet")
    }
    assert(expected.forall(entry => Set("notYet", "same", "retired").contains(entry.status)))
    val credited = expected.filter(ResearchOracle.creditedByM8)
    assertEquals(expected.filter(_.status == "same"), credited)
    assertEquals(credited.size, 2)
    assertEquals(expected.count(_.status == "retired"), 30)

  test("R17's M4 source writes were all replayed before their replay retired, and no M5/M4 heading is left open"):
    val audit = rows("r17-audit.tsv")
    assertEquals(ResearchOracle.ledger.filter(entry => entry.owner != "M8" && entry.status == "notYet"), Vector.empty)
    val expected = ResearchOracle.ledger.filter(entry =>
      entry.owner.startsWith("M4-") && entry.kind == "step" && entry.method.isEmpty
    )
    assert(expected.forall(_.status == "retired"))
    assertEquals(audit.size, 23)
    assertEquals(
      audit.map(_.take(5)),
      expected.map(entry =>
        Vector(entry.block.file, entry.block.line.toString, entry.block.heading, entry.kind, entry.owner)
      )
    )
    assertEquals(audit.map(_.take(2)).distinct.size, audit.size)
    assertEquals(expected.count(_.owner.startsWith("R")), 0)
    audit.foreach { fields =>
      assertEquals(fields.size, 6)
      assert(fields(5).nonEmpty)
    }
    assertEquals(
      ResearchOracle.ledger.groupMapReduce(_.status)(_ => 1)(_ + _),
      Map("same" -> 2, "retired" -> 281, "notYet" -> 144)
    )

  test("the four research-owned branch section markers contain no answer or import assertion"):
    val markers = ResearchOracle.ledger.filter(entry =>
      entry.kind == "section" && entry.owner.startsWith("R") &&
        Set("exchange", "links").contains(entry.block.file)
    )
    assertEquals(
      markers.map(entry => (entry.block.file, entry.block.line)),
      Vector("exchange" -> 1, "exchange" -> 662, "links" -> 1, "links" -> 618)
    )
    assert(markers.forall(entry => entry.block.body.trim.isEmpty && entry.status == "retired"))
    val refusal = ResearchOracle.ledger
      .find(entry => entry.block.file == "articles" && entry.block.line == 835)
      .getOrElse(fail("missing article tool refusal"))
    assertEquals(refusal.status, "retired")
    assert(refusal.prerequisites.contains("owner-2026-12-15-migration-6-MCP-refusal"))
