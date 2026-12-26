package com.histmersion
package server

import hearth.kindlings.jsoniterjson.Json
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

import scala.concurrent.duration.FiniteDuration

final class AutomationCaptureSuite extends FunSuite:
  override val munitTimeout: FiniteDuration = FiniteDuration(3, "min")

  private val roots = Vector("", "operations/")

  test("every compact input retains its hash and size budget, with incomplete S0 status explicit"):
    roots.foreach { root =>
      val capture = AutomationCapture.open(root)
      val manifest = capture.document("provenance.json")
      val files = capture.files
      assertEquals(files.map(_._1).distinct.size, files.size)
      val total = files.map { (name, hash) =>
        val content = capture.stored(name)
        assertEquals(DataOracle.digest(content), hash, name)
        assert(!String(content, UTF_8).contains("/Users/") && !String(content, UTF_8).contains("/var/folders/"), name)
        content.length
      }.sum
      capture.inputs.foreach { (name, content) =>
        if name != "scenario.json" then assertEquals(DataOracle.digest(content), name.stripSuffix(".json"))
        val text = String(content, UTF_8)
        assert(!text.contains("/Users/") && !text.contains("/var/folders/"), name)
      }
      assertEquals(total, AutomationCapture.number(manifest, "bytes"))
      assert(total + capture.bytes("provenance.json").length < 4000000)
      assertEquals(DataOracle.field(manifest, "complete").asBoolean, Some(false))
      val scenario = capture.document("scenario.json")
      assertEquals(DataOracle.text(scenario, "master"), AutomationLedger.manifest.master)
      assertEquals(AutomationCapture.number(scenario, "port"), 55473)
      assertEquals(DataOracle.field(scenario, "updates").asBoolean, Some(false))
    }

  test("every table and complete row digest reconstructs across all before and after states"):
    roots.foreach { root =>
      val capture = AutomationCapture.open(root)
      val summaries = capture.summaries
      assert(summaries.nonEmpty)
      summaries.foreach(_.values.foreach { table =>
        assertEquals(AutomationCapture.strings(table, "row_digests").size, AutomationCapture.number(table, "rows"))
        assert(DataOracle.text(table, "sha256").matches("[0-9a-f]{64}"))
      })
      assert(summaries.head.contains("source_chunks"))
      assert(summaries.head.contains("instance"))
      val initial = DataOracle
        .field(capture.document("scenario.json"), "initial")
        .asObject
        .getOrElse(fail("missing initial inputs"))
      initial.fields.foreach { (database, reference) =>
        assert(database.endsWith("_test"))
        assert(capture.expand(Json.obj("input" -> reference)).asObject.exists(_.fields.nonEmpty))
      }
    }

  test("capture links resolve actual events while all production ownership stays notYet"):
    val evidence = DataOracle.json(DataOracle.resource("m9/evidence.json"))
    val captures = DataOracle.array(evidence, "captures")
    val sections = AutomationLedger.sections
    val scenarios = roots.map(root => root -> AutomationCapture.open(root)).toMap
    val eventsByRoot = scenarios.view.mapValues(_.events).toMap
    captures.foreach { capture =>
      val section = sections
        .find(section =>
          section.answer == DataOracle.text(capture, "answer") &&
            section.test == DataOracle.text(capture, "test")
        )
        .getOrElse(fail("unowned capture"))
      assertEquals(section.state, "notYet")
      assertEquals(section.capture, DataOracle.text(capture, "capture"))
      assertEquals(section.owner, DataOracle.text(capture, "owner"))
      val events = eventsByRoot(DataOracle.text(capture, "root"))
      val raw = events.map(DataOracle.text(_, "raw_sha256")).toSet
      assert(AutomationCapture.strings(capture, "artifacts").forall(raw.contains))
      AutomationCapture.strings(capture, "events").foreach { reference =>
        val index = reference.split("#event=", 2).last.toIntOption.getOrElse(fail("invalid event reference"))
        assert(
          events.exists(event =>
            AutomationCapture.number(event, "index") == index &&
              DataOracle.text(event, "test") == section.test
          )
        )
      }
    }
    assert(captures.nonEmpty)
    assert(sections.forall(_.state == "notYet"))
    roots.foreach { root =>
      val capture = scenarios(root)
      eventsByRoot(root).filter(_.asObject.exists(_("input").isDefined)).foreach { event =>
        val _ = capture.expand(DataOracle.field(event, "input"))
      }
    }

  test("the owner selected current master and every original and additional test was captured"):
    val tests = DataOracle.array(DataOracle.json(DataOracle.resource("m9/fresh-tests.json")), "tests")
    assertEquals(tests.size, 3)
    assert(
      tests.forall(test =>
        DataOracle.text(test, "state") == "notYet" && DataOracle.text(test, "reference") == "current master" &&
          DataOracle.text(test, "capture") == "recorded"
      )
    )
    val inputs = DataOracle.json(DataOracle.resource("m9/definition-inputs.json"))
    assert(DataOracle.array(inputs, "files").exists(file => DataOracle.text(file, "path") == "docs/writing-guide.md"))
    val report = DataOracle.field(AutomationCapture.open("").document("scenario.json"), "report")
    assertEquals(
      DataOracle.array(report, "captured").size + DataOracle.array(report, "missing").size,
      AutomationCapture.number(report, "expected_run_blocks")
    )
    assertEquals(DataOracle.array(report, "captured").size, 194)
    assert(DataOracle.array(report, "discrepancies").isEmpty)
    assert(DataOracle.array(report, "missing").isEmpty)

  test("unsafe roots and input references fail before reading resources"):
    val _ = intercept[IllegalArgumentException](AutomationCapture.stored(root = "../", name = "scenario.json"))
    val _ = intercept[IllegalArgumentException](AutomationCapture.stored(root = "", name = "../outside.json"))
    val capture = AutomationCapture.open("")
    val _ = intercept[IllegalArgumentException] {
      capture.expand(Json.obj("input" -> Json.fromString("../outside.json")))
    }
