package com.histmersion
package server

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class AutomationLedgerSuite extends FunSuite:
  test("the 21 current master answers retain their byte hashes and source pin"):
    val manifest = AutomationLedger.manifest
    assertEquals(manifest.master, "411ba5c21f77bb722d9e4423279904fb4d9ef256")
    assertEquals(manifest.answers.size, 21)
    manifest.answers.foreach { answer =>
      val text = DataOracle.resource(answer.resource)
      assertEquals(DataOracle.digest(text), answer.sha256, answer.answer)
      assertEquals(text.linesIterator.size, answer.lines, answer.answer)
    }

  test("all 194 exact run blocks have one owner and their ordered section digest"):
    val sections = AutomationLedger.sections
    assertEquals(sections.map(section => section.answer -> section.test).distinct.size, sections.size)
    val runs = sections.filter(_.answer.startsWith("automation/runs/"))
    assertEquals(runs.size, 194)
    AutomationLedger.manifest.answers.filter(_.answer.startsWith("automation/runs/")).foreach { answer =>
      val blocks = AutomationLedger.blocks(DataOracle.resource(answer.resource))
      val owned = runs.filter(_.answer == answer.answer)
      assertEquals(owned.map(_.test), blocks.map(_._1), answer.answer)
      assertEquals(owned.map(_.sha256), blocks.map((_, text) => DataOracle.digest(text)), answer.answer)
    }
    sections.foreach { section =>
      assert(section.owner.matches("S\\d+"), section.test)
      assert(section.prerequisites.nonEmpty, section.test)
      assertEquals(section.state, "notYet")
      assert(Set("notRun", "partial", "drift").contains(section.capture), section.test)
      assert(section.artifacts.nonEmpty, section.test)
    }

  test("nested Markdown headings remain payload of the exact test"):
    assertEquals(
      AutomationLedger.blocks("=== first\n## nested\nbody\n\n=== second\n"),
      Vector("first" -> "=== first\n## nested\nbody\n\n", "second" -> "=== second\n")
    )

  test("a frozen answer or incomplete dependency never receives execution credit"):
    val section = AutomationLedger.sections.head
    assert(AutomationLedger.replay(section, Set.empty, "copied answer").isLeft)
    val ready = section
      .modify(_.state)
      .setTo("same")
      .modify(_.capture)
      .setTo("passing")
      .modify(_.requests)
      .setTo(Vector("captured-request"))
    val actual = "actual service output\n"
    val matching = ready.modify(_.sha256).setTo(DataOracle.digest(actual))
    assert(AutomationLedger.replay(matching, Set(matching.owner), actual).isLeft)
    val executed = matching.prerequisites.appended(matching.owner).toSet
    assert(AutomationLedger.replay(matching, executed, "drift\n").isLeft)
    assertEquals(AutomationLedger.replay(matching, executed, actual), Right(actual))
