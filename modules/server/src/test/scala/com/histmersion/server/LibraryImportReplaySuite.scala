package com.histmersion
package server

import domain.library.oracle.LibraryOracle
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import munit.FunSuite
import sttp.client4.{basicRequest, SyncBackend}
import sttp.model.{Method, Uri}

import scala.concurrent.duration.Duration

final class LibraryImportReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def note: String =
    """---
      |citekey: zqeta2020_note
      |title: An Imported Note
      |authors: [Zqauthor, Ann]
      |year: 2020
      |tags: [zq-oracle, zq-note]
      |findings:
      |  - claim: a claim from a note
      |    lon: 34.5
      |    lat: 39.9
      |    period_start: -1300
      |    period_end: -1250
      |---
      |
      |A note about [[zqalpha1990_tell]].
      |""".stripMargin

  private def quoted(text: String): String =
    "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

  private def steps: Vector[(String, Method, String, String)] = Vector(
    (
      "import a note",
      Method.POST,
      "/api/sources/import",
      s"""{"text":${quoted(note)},"body":${quoted("# Body\n\ntext")}}"""
    ),
    ("import a note, refused", Method.POST, "/api/sources/import", """{"text":"no frontmatter"}"""),
    ("GET the imported note", Method.GET, "/api/sources/zqeta2020_note", "")
  )

  private def expected(step: String): LibraryWrittenReplay.Expected = step match
    case "import a note, refused" =>
      LibraryWrittenReplay.Expected.SameStatus("a refusal's body is next's problem: outcome, group, case, text")
    case "GET the imported note" =>
      LibraryWrittenReplay.Expected.Without(
        Set("illustration", "creator", "uid"),
        "illustration is media's (M7), the creator M9's attribution; a finding's uid " +
          "is next's own record"
      )
    case _ => LibraryWrittenReplay.Expected.Same

  private def named(database: Database): Map[String, String] =
    database.transactor
      .read(
        sql"""SELECT uid::text, 'source:' || citekey FROM sources
              UNION ALL SELECT uid::text, 'finding:' || id FROM findings
              UNION ALL SELECT origin::text, 'origin-of:zqeps1999_cited' FROM sources
                WHERE citekey = 'zqeta2020_note'"""
          .query[(String, String)]
          .rows
      )
      .fold(problems => fail(problems.toString), _.toMap)

  private def sent(backend: SyncBackend, port: Int, method: Method, path: String, body: String): (Int, String) =
    val request = basicRequest.method(method, Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
    val answer =
      if body.isEmpty then request.send(backend)
      else request.header("Content-Type", "application/json").body(body).send(backend)
    (answer.code.code, answer.body.merge)

  private def replayed: (Vector[String], Set[(String, String, String)]) =
    TestDatabase.scratch("importreplay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-import-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted(suite = "importreplay", script = LibraryOracle.resource("fixture-crafted.sql"))
        val blocks = OracleAnswer.blocks(LibraryOracle.resource("sources.txt")).map(block => block.name -> block).toMap
        LibraryOracleServer.served(database) { (client, port) =>
          val mismatches = steps.flatMap { (step, method, path, body) =>
            val block = blocks.getOrElse(step, fail(s"sources.txt has no step $step"))
            val (status, answered) = sent(client, port, method, path, body)
            val actual = OracleAnswer(named(database)).of(status, answered)
            expected(step) match
              case LibraryWrittenReplay.Expected.Same if actual != block.answer =>
                Some(s"$step\n--- master\n${block.answer}\n--- next\n$actual")
              case LibraryWrittenReplay.Expected.Without(fields, _) =>
                val trimmed = LibraryWrittenReplay.trimmed(block.answer, fields)
                val ours = LibraryWrittenReplay.trimmed(actual, fields)
                Option.when(ours != trimmed)(s"$step\n--- master, trimmed\n$trimmed\n--- next\n$ours")
              case LibraryWrittenReplay.Expected.SameStatus(_) if actual.take(4) != block.answer.take(4) =>
                Some(s"$step: master answered ${block.answer.take(3)}, next ${actual.take(3)}")
              case LibraryWrittenReplay.Expected.Same | LibraryWrittenReplay.Expected.SameStatus(_) |
                  LibraryWrittenReplay.Expected.NotYet(_) =>
                None
          }
          val edges = database.transactor
            .read(
              sql"SELECT src, dst, kind FROM edges WHERE src = 'zqeta2020_note'".query[(String, String, String)].rows
            )
            .fold(problems => fail(problems.toString), _.toSet)
          (mismatches, edges)
        }
      }
    }

  test("master's import lines in sources.txt are answered by next as master answered them, over HTTP"):
    val (mismatches, edges) = replayed
    assertEquals(mismatches.mkString("\n\n"), "")
    assertEquals(edges, Set(("zqeta2020_note", "zqalpha1990_tell", "references")))
