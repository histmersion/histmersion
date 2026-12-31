package com.histmersion
package server

import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

final class DataCaptureOracleSuite extends FunSuite:
  test("compact provenance retains the pin, original comparisons and source capture hash"):
    val provenance = DataReplay.document("provenance.json")
    assertEquals(DataOracle.text(provenance, "master"), DataOracle.master)
    assertEquals(DataOracle.text(provenance, "format"), "scenario-replay-v1")
    assertEquals(DataOracle.field(provenance, "port").asNumber.flatMap(_.toInt), Some(55473))
    assertEquals(DataOracle.text(provenance, "manifest"), DataOracle.digest(DataOracle.resource("m8/answers.json")))
    assertEquals(
      DataOracle.text(provenance, "source_provenance"),
      "351aa31e38699667e65f46f22d3f1fd9fd05c564803938905fe3f360ed67c0cc"
    )
    val reports = DataOracle.field(provenance, "comparisons").asObject.getOrElse(fail("missing original reports"))
    assertEquals(reports.fields.size, 7)
    reports.fields.foreach { (suite, report) =>
      assert(DataOracle.field(report, "tests").asNumber.flatMap(_.toInt).exists(_ > 0), suite)
      assert(DataOracle.text(report, "sha256").matches("[0-9a-f]{64}"), suite)
    }

  test("all retained inputs are hashed and the compact capture fits within four MB"):
    val artifacts = DataOracle
      .field(DataReplay.document("provenance.json"), "artifacts")
      .asObject
      .getOrElse(fail("missing artifact manifest"))
    val sizes = artifacts.fields.map { (name, expected) =>
      assert(!name.endsWith(".sql"), name)
      val content = DataReplay.bytes(name)
      assertEquals(DataOracle.digest(content), expected.asString.getOrElse(fail("invalid hash")), name)
      val text = String(content, UTF_8)
      assert(!text.contains("/Users/") && !text.contains("/var/folders/"), name)
      content.length
    }
    assert(sizes.sum + DataReplay.bytes("provenance.json").length < 4000000)
    assertEquals(artifacts.fields.count(_._1.endsWith("-base.json")), DataReplay.scenarios.size)

  test("all 763 HTTP requests retain their ordered inputs and paired master responses"):
    val requests = DataReplay.scenarios.flatMap { scenario =>
      val suite = DataOracle.text(scenario, "suite")
      val requests = DataReplay.requests(suite)
      assertEquals(requests.map(_.index), requests.indices.toVector, suite)
      requests.foreach { request =>
        assert(request.database.endsWith("_test"))
        assert(request.path.startsWith("/api/") || request.path == "/mcp", request.path)
        val _ = DataReplay.verified(request.body)
        val _ = DataReplay.expected(request)
      }
      val databases = DataOracle.array(scenario, "databases").flatMap(_.asString).toSet
      val finalStates =
        DataReplay.document(DataOracle.text(scenario, "final")).asObject.getOrElse(fail("no final states"))
      assertEquals(finalStates.fields.map(_._1).toSet, databases)
      finalStates.fields.foreach { (_, state) =>
        val tables = DataOracle.field(state, "tables").asObject.getOrElse(fail("no row digests"))
        assert(tables.fields.nonEmpty)
        tables.fields.foreach { (_, table) =>
          assert(DataOracle.text(table, "sha256").matches("[0-9a-f]{64}"))
          assertEquals(
            DataOracle.array(table, "row_digest").size,
            DataOracle.field(table, "rows").asNumber.flatMap(_.toInt).getOrElse(fail("no row count"))
          )
        }
      }
      requests
    }
    assertEquals(requests.size, 763)
    assertEquals(requests.map(_.source).distinct.size, requests.size)

  test("every ledger entry retains an immutable answer or a pinned scenario capture link"):
    val captures = DataReplay.scenarios.flatMap { scenario =>
      val requests = DataReplay.requests(DataOracle.text(scenario, "suite")).map(_.source)
      val finals = DataReplay
        .document(DataOracle.text(scenario, "final"))
        .asObject
        .toVector
        .flatMap(_.fields)
        .map((_, state) => DataOracle.text(state, "source_capture"))
      requests ++ finals
    }.toSet
    val known = captures ++ DataOracle.answers.map(_.sha256)
    DataOracle.steps.foreach(step => assert(step.artifacts.nonEmpty && step.artifacts.forall(known), step.id))

  test("captured comparison projections still match master's kept answer files; only retired replays' are gone"):
    DataReplay.records("projections.jsonl").foreach { projection =>
      if DataOracle.text(projection, "kind") == "answer" then
        val answer = DataOracle.text(projection, "answer")
        if DataCaptureOracleSuite.retiredAnswers(answer) then
          assert(!DataCaptureOracleSuite.kept(answer), s"$answer is retired but still on the class path")
        else
          assertEquals(
            DataOracle.digest(DataOracle.resource(answer)),
            DataOracle.text(DataOracle.field(projection, "body"), "sha256"),
            answer
          )
      else
        val _ = DataReplay.verified(DataOracle.field(projection, "body"))
    }

object DataCaptureOracleSuite:
  def retiredAnswers(answer: String): Boolean =
    Set("events", "evidence", "gazetteer", "map", "passages", "periods", "places", "written")
      .map(name => s"catalogue/$name.txt")(
        answer
      )

  def kept(answer: String): Boolean =
    Option(getClass.getClassLoader.getResource(s"oracle/$answer")).nonEmpty
