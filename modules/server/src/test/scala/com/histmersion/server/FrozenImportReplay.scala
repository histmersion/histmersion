package com.histmersion
package server

import util.database.{DatabaseSettings, TestDatabase}
import util.storage.{Files, Location}

import munit.Assertions.*
import sttp.model.Method

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

object FrozenImportReplay:
  def accepted(step: DataOracle.Step): Boolean = Set(
    "data/import.txt:1",
    "data/import.txt:204",
    "data/import.txt:220",
    "data/import.txt:263",
    "data/import.txt:293",
    "library/exchange.txt:273",
    "library/exchange.txt:1434",
    "library/exchange.txt:1522",
    "research/exchange.txt:573",
    "research/exchange.txt:1310",
    "research/exchange.txt:1396",
    "catalogue/data.txt:353",
    "catalogue/exchange.txt:4363",
    "media/exchange.txt:43",
    "media/exchange.txt:780"
  )(step.id)

  def credited(step: DataOracle.Step): Boolean = step.owner == "S8" && !accepted(step) && Set(
    "library/exchange.txt",
    "research/exchange.txt",
    "catalogue/data.txt",
    "catalogue/exchange.txt",
    "media/exchange.txt"
  )(step.answer)

  def corrected(request: Int, heading: String): Unit =
    val requests = DataReplay.requests("CatalogueOracleSuite")
    val bytes = DataReplay.expected(requests(533)).body
    val names = BundleListing.names(bytes, "xcat")
    TestDatabase.scratch(s"m8_s8_corrected_${request.toString}") { settings =>
      correctedHere(
        settings,
        requests(request),
        heading = heading,
        names = names,
        clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC),
        before = Some(bytes)
      )
    }

  def correctedHere(
      settings: DatabaseSettings,
      captured: DataReplay.Request,
      heading: String,
      names: Map[String, String],
      clock: Clock,
      before: Option[Vector[Byte]] = None
  ): Unit =
    val steps = DataOracle.steps.filter(_.answer == "catalogue/exchange.txt")
    val start = steps.indexWhere(_.heading == heading)
    assert(start >= 0, heading)
    val expected = DataOracle.block(steps(start), steps.lift(start + 1))
    val golden = expected.linesIterator.drop(1).mkString("\n").stripPrefix("200 ")
    val _ = Files
      .temporary(Location.Scratch) {
        val installed = DataWorkHarness.installed(
          summon[Files],
          settings,
          Vector("init.auto = false"),
          clock
        )
        val exit = DataWorkHarness.production(
          installed.context,
          send =>
            before.foreach { bytes =>
              val imported = send(DataWorkHarness.Call.bytes(Method.POST, "/api/bundle/import", bytes))
              assertEquals(imported.status, 200, imported.text)
            }
            val answered = send(
              DataWorkHarness.Call(
                Method.PATCH,
                captured.path,
                Some(DataWorkHarness.Call.Body(captured.input, "application/json"))
              )
            )
            assertEquals(answered.status, DataReplay.expected(captured).status, answered.text)
            val actual =
              s"$heading\n200 ${CatalogueReplaySuite.recorded(body = answered.text, names = names, golden = golden)}\n"
            assertEquals(actual, expected)
        )
        assertEquals(exit, ServerExit.Stopped)
      }
      .fold(problems => fail(problems.toString), identity)
  def replay(
      suite: String,
      answer: String,
      instance: String,
      imports: Vector[Int],
      headings: Map[Int, String],
      rowHeadings: Map[Int, String],
      columns: Vector[(String, String)],
      normalized: (String, Map[String, String]) -> String = FrozenImportReplay.row,
      labels: Vector[Int] = Vector.empty,
      after: Map[Int, Vector[Int]] = Map.empty,
      omissions: Map[Int, Map[String, String]] = Map.empty
  ): Unit =
    val requests = DataReplay.requests(suite)
    val steps = DataOracle.steps.filter(_.answer == answer)
    val clock = Clock.fixed(Instant.parse("2026-12-20T03:04:05Z"), ZoneOffset.UTC)
    val failures = Vector.newBuilder[String]
    val responses = Vector.newBuilder[(String, String)]
    val labelled =
      labels.flatMap(index => BundleListing.names(DataReplay.expected(requests(index)).body, instance)).toMap
    imports.map(requests(_).database).distinct.foreach { name =>
      TestDatabase.scratch(
        s"m8_s8_${suite}_${answer}_${imports.map(requests(_).database).distinct.indexOf(name).toString}"
      ) { settings =>
        val _ = Files
          .temporary(Location.Scratch) {
            val installed = DataWorkHarness.installed(summon[Files], settings, Vector("init.auto = false"), clock)
            val known = AtomicReference(Map.empty[String, String])
            val exit = DataWorkHarness.production(
              installed.context,
              send =>
                imports.filter(index => requests(index).database == name).foreach { index =>
                  val request = requests(index)
                  val bytes =
                    DataReplay.expected(requests(request.bodyFrom.getOrElse(fail("no captured archive")))).body
                  val present = known.get() ++ BundleListing.names(bytes, instance)
                  val links = BundleListing
                    .entries(bytes)
                    .filter(_.path == "entities/asset-links.ndjson")
                    .flatMap { entry =>
                      String(entry.data, UTF_8).linesIterator
                        .map(DataOracle.json)
                        .map { link =>
                          val asset =
                            present.getOrElse(DataOracle.text(link, "assetUid"), fail("missing link asset identity"))
                          DataOracle.text(
                            link,
                            "uid"
                          ) -> s"asset-link:${asset.stripPrefix("asset:")}:${DataOracle.text(link, "relation")}:${DataOracle.text(link, "targetType")}:${DataOracle.text(link, "targetId")}"
                        }
                        .toVector
                    }
                    .toMap
                  val names = known.updateAndGet(_ ++ present ++ links ++ labelled)
                  val result = send(DataWorkHarness.Call.bytes(Method.POST, request.path, bytes))
                  assertEquals(result.status, DataReplay.expected(request).status, result.text)
                  assertEquals(DataOracle.field(DataOracle.json(result.text), "ok").asBoolean, Some(true))
                  after.getOrElse(index, Vector.empty).foreach { following =>
                    val captured = requests(following)
                    val changed = send(
                      DataWorkHarness.Call(
                        Method(captured.method),
                        captured.path,
                        Some(DataWorkHarness.Call.Body(captured.input, "application/json"))
                      )
                    )
                    assertEquals(changed.status, DataReplay.expected(captured).status, changed.text)
                  }
                  val exported = send(DataWorkHarness.Call.plain(Method.POST, "/api/bundle"))
                  assertEquals(exported.status, 200, exported.text)
                  val digest = DataOracle.text(DataOracle.json(exported.text), "sha256")
                  val downloaded = send(DataWorkHarness.Call.plain(Method.GET, s"/api/bundles/$digest"))
                  assertEquals(downloaded.status, 200, downloaded.text)
                  val blobs = BundleListing
                    .entries(downloaded.body)
                    .filter(_.path.startsWith("blobs/"))
                    .map(entry => entry.path -> entry.data.toVector)
                    .toMap
                  BundleListing.entries(bytes).filter(_.path.startsWith("blobs/")).foreach { entry =>
                    assertEquals(blobs.get(entry.path), Some(entry.data.toVector), entry.path)
                  }
                  headings.get(index).foreach { heading =>
                    val start = steps.indexWhere(_.heading == heading)
                    assert(start >= 0, heading)
                    val step = steps(start)
                    val expected = DataOracle.block(step, steps.lift(start + 1))
                    val normal = OracleAnswer(names).of(result.status, result.text)
                    val body = OracleAnswer.without(normal, Set("ok")).drop(4)
                    val recorded = LibraryApplyReplaySuite.recorded(body, names)
                    val status = if expected.linesIterator.drop(1).next().startsWith("200 ") then "200 " else ""
                    responses += step.id -> s"$status${OracleAnswer.laidOut(OracleAnswer.sorted(DataOracle.json(recorded)))}"
                  }
                  rowHeadings.get(index).foreach { heading =>
                    val start = steps.indexWhere(_.heading == heading)
                    if !headings.get(index).contains(heading) then
                      assertEquals(DataOracle.block(steps(start), steps.lift(start + 1)), s"$heading\n")
                    steps
                      .drop(start + 1)
                      .takeWhile(_.heading.startsWith("## "))
                      .filter(step => step.kind == "table" && step.owner == "S8")
                      .foreach { tableStep =>
                        val table = tableStep.heading.stripPrefix("## ").takeWhile(_ != ' ')
                        val projection = columns.find(_._1 == table).getOrElse(fail(s"missing projection $table"))
                        val golden = DataOracle.block(tableStep, steps.lift(steps.indexOf(tableStep) + 1))
                        val rows = projected(settings, projection, names, normalized)
                        val absent = golden.linesIterator.filter(_.endsWith("(no such table)")).toVector
                        absent.foreach { header =>
                          val name = header.stripPrefix("## ").takeWhile(_ != ' ')
                          assertEquals(
                            BundleImportRows.query(
                              settings,
                              s"SELECT to_jsonb(t)::text FROM information_schema.tables t WHERE table_schema = 'public' AND table_name = '$name' ORDER BY table_name"
                            ),
                            Vector.empty
                          )
                        }
                        val section =
                          rendered(projection._1, rows) + absent.mkString("", "\n", if absent.isEmpty then "" else "\n")
                        if section != golden then failures += s"${tableStep.id}\nexpected: $golden\nactual: $section"
                      }
                    val before =
                      columns
                        .map(projection =>
                          projection._1 -> projected(settings, projection, names, FrozenImportReplay.stored)
                        )
                        .toMap
                    val remembered = omissions.get(index).map { expected =>
                      val rows = BundleImportRows
                        .query(settings, "SELECT to_jsonb(x)::text FROM alias_tombstones x ORDER BY alias")
                      val actual = rows
                        .map(DataOracle.json)
                        .map(row =>
                          DataOracle.text(row, "alias") -> names.getOrElse(DataOracle.text(row, "source_uid"), "UUID")
                        )
                        .toMap
                      assertEquals(actual, expected)
                      val here = BundleImportRows
                        .query(settings, "SELECT id::text FROM instance ORDER BY id")
                        .headOption
                        .getOrElse(fail("instance"))
                      assert(rows.map(DataOracle.json).forall(row => DataOracle.text(row, "origin") == here))
                      rows
                    }
                    val repeated = send(DataWorkHarness.Call.bytes(Method.POST, request.path, bytes))
                    assertEquals(repeated.status, 200, repeated.text)
                    val again = columns
                      .map(projection =>
                        projection._1 -> projected(settings, projection, names, FrozenImportReplay.stored)
                      )
                      .toMap
                    remembered.foreach(rows =>
                      assertEquals(
                        BundleImportRows
                          .query(settings, "SELECT to_jsonb(x)::text FROM alias_tombstones x ORDER BY alias"),
                        rows
                      )
                    )
                    columns.filter(projection => again(projection._1) != before(projection._1)).foreach { projection =>
                      failures += s"idempotence ${projection._1}\nbefore:\n${rendered(projection._1, before(projection._1))}\nafter:\n${rendered(projection._1, again(projection._1))}"
                    }
                  }
                }
            )
            assertEquals(exit, ServerExit.Stopped)
          }
          .fold(problems => fail(problems.toString), identity)
      }
    }
    val answered = responses.result()
    steps.filter(step => answered.exists(_._1 == step.id)).foreach { step =>
      val expected = DataOracle.block(step, steps.lift(steps.indexOf(step) + 1))
      val actual =
        step.heading + "\n" + answered.collect { case (id, body) if id == step.id => body }.mkString("\n") + "\n"
      if actual != expected then failures += s"${step.id}\nexpected: $expected\nactual: $actual"
    }
    val mismatches = failures.result()
    assert(mismatches.isEmpty, mismatches.mkString("\n\n"))

  private def projected(
      settings: DatabaseSettings,
      projection: (String, String),
      names: Map[String, String],
      normalized: (String, Map[String, String]) -> String
  ): Vector[String] =
    BundleImportRows
      .query(
        settings,
        if projection._2.startsWith("SELECT ") then projection._2 + " ORDER BY 1"
        else
          s"SELECT to_jsonb(x)::text FROM (SELECT ${projection._2} FROM \"${projection._1}\") x ORDER BY to_jsonb(x)::text"
      )
      .map(row => normalized(row, names))
      .sorted

  def row(row: String, names: Map[String, String]): String =
    BundleImportRows.compact(OracleAnswer.sorted(DataOracle.json(LibraryApplyReplaySuite.recorded(row, names))))

  def stored(row: String, names: Map[String, String]): String =
    val _ = names
    BundleImportRows.compact(OracleAnswer.sorted(DataOracle.json(row)))

  private def rendered(table: String, rows: Vector[String]): String =
    s"## $table ${rows.size.toString} rows\n" + rows.mkString("", "\n", if rows.isEmpty then "" else "\n")

  def library: Vector[(String, String)] = Vector(
    "sources" -> "citekey, title, authors, doi, year, venue, status, topics, regions, tags, summary, notes, period::text, ocr_markdown, sha256, origin",
    "source_aliases" -> "alias, citekey",
    "source_chunks" -> "citekey, ord, heading",
    "source_identifiers" -> "*",
    "findings" -> "id, citekey, claim, region_name, ST_AsText(geom) AS geom, period::text, period_name, tags, confidence",
    "finding_places" -> "*",
    "edges" -> "*",
    "unresolved_edges" -> "*",
    "assessments" -> "*",
    "tombstones" -> "kind, uid",
    "uid_aliases" -> "*",
    "queue_items" -> "list, text, topic, status"
  )
