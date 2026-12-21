package com.histmersion
package server

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class DataOracleSuite extends FunSuite:
  test("every M8 answer retains the pinned master's bytes and line count"):
    assertEquals(
      DataOracle.digest(DataOracle.resource("m8/answers.json")),
      "dd9cc702f1d5512e515eaae1ae317b8f8511302157d67d1e1263f43822952ca6"
    )
    assertEquals(DataOracle.text(DataOracle.manifest, "master"), DataOracle.master)
    val answers = DataOracle.answers
    assertEquals(answers.map(_.name).distinct.size, answers.size)
    answers.foreach { answer =>
      val content = DataOracle.resource(answer.name)
      assertEquals(DataOracle.digest(content), answer.sha256, answer.name)
      assertEquals(content.linesIterator.size, answer.lines, answer.name)
    }
    assertEquals(answers.find(_.name == "merge/plans.txt").map(_.lines), Some(24602))
    assertEquals(answers.count(_.existing), 7)

  test("the ledger covers each complete answer without discarding payload or array order"):
    val steps = DataOracle.steps
    assertEquals(steps.map(_.id).distinct.size, steps.size)
    DataOracle.answers.foreach { answer =>
      val entries = steps.filter(_.answer == answer.name)
      assert(entries.nonEmpty, answer.name)
      assertEquals(entries.head.line, 1, answer.name)
      assertEquals(entries.map(_.line), entries.map(_.line).sorted, answer.name)
      val blocks = entries.zip(entries.drop(1).map(Some(_)) :+ None).map { (step, following) =>
        val block = DataOracle.block(step, following)
        assertEquals(DataOracle.digest(block), step.sha256, step.id)
        if step.heading != "<document>" then assertEquals(block.linesIterator.next(), step.heading, step.id)
        block
      }
      assertEquals(blocks.mkString, DataOracle.resource(answer.name), answer.name)
    }
    assertEquals(steps.map(_.answer).toSet, DataOracle.answers.map(_.name).toSet)

  test("execution credit belongs only to the planner, resolution, import, note and apply replays"):
    val owners =
      Set("S1", "S2", "S3", "S4", "S5a", "S5b", "S5c", "S5d", "S5e", "S6", "S7", "S8", "S9", "S10", "S11", "S12", "S13")
    DataOracle.steps.foreach { step =>
      assert(owners(step.owner), step.id)
      assert(step.dependencies.nonEmpty, step.id)
      val executed = (step.answer == "data/import.txt" && step.heading.startsWith("## ") &&
        BundleImportRows.tables.contains(step.heading.split(" ")(1))) || step.answer == "merge/plans.txt" ||
        step.answer == "data/notes.txt" ||
        (step.answer == "library/exchange.txt" && Set("S7", "S9")(step.owner)) ||
        (Set("research/exchange.txt", "media/exchange.txt")(step.answer) && step.owner == "S9") ||
        (step.answer == "catalogue/exchange.txt" && step.owner == "S9" && !CatalogueReplaySuite.open.contains(
          step.id
        )) ||
        (step.answer == "data/merge.txt" && Set(
          "# the session",
          "# the plan",
          "# the resolution file and how it reads back",
          "# applied",
          "# merges",
          "# the merge",
          "# the ledger"
        )(
          step.heading
        )) ||
        (step.answer == "data/merge.txt" && step.kind == "table" &&
          !DataMergePlanReplaySuite.proposed(step.heading.stripPrefix("## ").takeWhile(_ != ' '))) ||
        (Set("library/exchange.txt", "research/exchange.txt", "catalogue/exchange.txt", "media/exchange.txt")(
          step.answer
        ) &&
          step.kind == "plan" && step.owner == "S6") ||
        (step.answer == "library/lint.txt" && LibraryLintReplaySuite.credited(step.heading)) ||
        step.answer == "registries/data.txt" || step.answer == "alias-tables.txt" ||
        (step.answer == "job-kinds.txt" && step.line != 111) ||
        DataMergePlanReplaySuite.harnessCredited(step) ||
        (step.answer == "data-tree.txt" && DataTreeReplaySuite.served(step.heading) &&
          DataTreeReplaySuite.differing(step.heading) == step.heading) ||
        Set("data/lint.txt:1", "catalogue/data.txt:1")(step.id) ||
        ServedToolReplaySuite.credited(step.id) || FrozenImportReplay.credited(step)
      assertEquals(
        step.status,
        if executed then "same" else if FrozenImportReplay.accepted(step) then "accepted" else "notYet",
        step.id
      )
      assert(step.artifacts.nonEmpty, step.id)
      assert(step.artifacts.forall(_.matches("[0-9a-f]{64}")), step.id)
      if !executed then assert(DataOracle.replay(step)(fail("an unimplemented step executed")).isLeft, step.id)
    }
    assertEquals(DataOracle.steps.count(_.status == "same"), 1108)
    assertEquals(DataOracle.steps.count(_.status == "accepted"), 10)
    assertEquals(
      DataOracle.steps.filter(_.owner == "S8").groupMapReduce(_.status)(_ => 1)(_ + _),
      Map("same" -> 180, "accepted" -> 10, "notYet" -> 5)
    )

  test("catalogue's three and media's two plan rounds remain individually accountable"):
    def rounds(file: String): Vector[String] =
      DataOracle.steps
        .filter(step => step.answer == s"$file/exchange.txt" && step.heading.startsWith("# the plan, round "))
        .map(_.heading)
    assertEquals(rounds("catalogue"), Vector("# the plan, round 1", "# the plan, round 2", "# the plan, round 3"))
    assertEquals(rounds("media"), Vector("# the plan, round 1", "# the plan, round 2"))
    val media = DataOracle.steps.filter(step => step.answer == "media/exchange.txt" && step.kind == "plan")
    assert(media.forall(step => step.status == "same" && step.dependencies.contains("S5d")))

  test("resolution-file comments remain payload and all domain exchange files are assigned"):
    val steps = DataOracle.steps
    assert(!steps.exists(_.heading.startsWith("# resolutions for bundle ")))
    Vector("library", "research", "catalogue", "media").foreach { domain =>
      assert(steps.exists(_.answer == s"$domain/exchange.txt"), domain)
    }
    val resolution = steps
      .find(step => step.answer == "data/merge.txt" && step.heading.contains("resolution file"))
      .getOrElse(fail("no resolution payload"))
    assertEquals(resolution.owner, "S7")
    assertEquals(steps.filter(_.answer == "merge/plans.txt").count(_.heading.startsWith("=== ")), 16)

  test("a claimed same step must execute and reproduce its original section bytes"):
    val steps = DataOracle.steps.filter(_.answer == "data/backup.txt")
    val first = steps.head.modify(_.status).setTo("same")
    val expected = DataOracle.block(first, steps.drop(1).headOption)
    assertEquals(DataOracle.replay(first)(expected), Right(expected))
    assert(DataOracle.replay(first)(expected + "changed").isLeft)
    val accepted = first.modify(_.status).setTo("accepted")
    assert(DataOracle.replay(accepted)(fail("an accepted difference cannot acquire exact byte credit")).isLeft)
