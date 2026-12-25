package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.DatabaseSettings
import util.database.TestDatabase
import util.runtime.Scope
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite
import sttp.model.Method

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.HexFormat

import scala.concurrent.duration.Duration as ScalaDuration

final class DataTreeSuite extends FunSuite:
  import DataTreeSuite.*

  override val munitTimeout: ScalaDuration = ScalaDuration(300, "s")

  private def accepted[A](result: Either[?, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def databaseNow(database: DatabaseSettings): Instant =
    val stamped = BundleImportRows.query(
      database,
      """SELECT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')"""
    )
    Instant.parse(stamped.headOption.getOrElse(fail("the database answered no time")))

  private def field(json: String, name: String): Option[String] =
    DataOracle.json(json).asObject.flatMap(_(name)).flatMap(_.asString)

  test("a served run keeps the settings and their backup, the log, the upload's original and the acquire spool"):
    val (exit, tree, config, backup) = TestDatabase.scratch("data_tree") { database =>
      accepted(Files.temporary(Location.Scratch) {
        val scratch = summon[Files]
        val installed = DataWorkHarness.installed(
          scratch,
          database,
          Vector("limits.search = 5"),
          Clock.fixed(databaseNow(database), ZoneOffset.UTC)
        )
        val exit = DataWorkHarness.production(
          installed.context,
          send =>
            assertEquals(send(DataWorkHarness.Call.plain(Method.GET, "/api/health")).status, 200)
            assertEquals(send(DataWorkHarness.Call.plain(Method.GET, "/api/about")).status, 200)
            Vector("7", "9").foreach { value =>
              val page = send(DataWorkHarness.Call.plain(Method.GET, "/api/settings?prefix=limits")).text
              val version = field(page, "version").getOrElse(fail(page.take(300)))
              val written = send(
                DataWorkHarness.Call.json(
                  Method.POST,
                  "/api/settings",
                  s"""{"changes":[{"key":"histmersion.limits.search","value":"$value"}],"version":"$version","literalConsent":false,"reload":false}"""
                )
              )
              assertEquals(written.status, 200, written.text)
            }
            val reloaded = send(DataWorkHarness.Call.plain(Method.POST, "/api/config/reload"))
            assertEquals(reloaded.status, 200, reloaded.text)
            val upload = send(
              DataWorkHarness.Call.bytes(
                Method.POST,
                "/api/ingest?citekey=zz_data_tree&force=true",
                uploaded.getBytes(UTF_8).toVector
              )
            )
            assertEquals(upload.status, 202, upload.text)
            val job = field(upload.text, "jobId").getOrElse(fail(upload.text))
            def awaited(left: Int): String =
              val status = send(DataWorkHarness.Call.plain(Method.GET, s"/api/jobs/$job")).text
              val stage = field(status, "status")
              if stage.contains("done") || stage.contains("failed") || left == 0 then status
              else
                Scope.sleep(Duration.ofMillis(100))
                awaited(left - 1)
            val done = awaited(300)
            assert(done.contains("\"done\"") || done.contains("\"failed\""), done)
        )
        val _ = accepted(
          scratch.write(Key("run/acquire-spool/zz_data_tree/paper.pdf"), Content.utf8("%PDF-1.4 spooled"))
        )
        (
          exit,
          DataTreeSuite.paths(scratch, Key("run")),
          accepted(scratch.read(Key("run/config/histmersion.conf"))).text,
          accepted(scratch.read(Key("run/config/histmersion.conf.bak"))).text
        )
      })
    }
    assertEquals(exit, ServerExit.Stopped)
    assertEquals(tree.filterNot(_.startsWith("basemap/")), expected)
    assertEquals(backup, config.replaceFirst("search = 9", "search = 7"), config)
    assert(config.contains("search = 9"), config)

object DataTreeSuite:
  def uploaded: String = "%PDF-1.4 data tree"

  def sha256(text: String): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8)))

  def expected: Vector[String] = Vector(
    "acquire-spool/",
    "acquire-spool/zz_data_tree/",
    "acquire-spool/zz_data_tree/paper.pdf",
    "config/",
    "config/histmersion.conf",
    "config/histmersion.conf.bak",
    "config/mcp.key",
    "data/",
    "data/gazetteer/",
    "data/gazetteer/lpf/",
    "data/logs/",
    "data/logs/structured/",
    "data/logs/structured/events-DAY.jsonl",
    "spool/",
    s"spool/${sha256(uploaded)}.pdf"
  )

  def paths(files: Files^, top: Key): Vector[String] =
    def visit(key: Key): Vector[String] =
      files.list(key).fold(problems => throw IllegalStateException(problems.toString), identity).flatMap { child =>
        val relative = child.shown.stripPrefix(top.shown + "/")
        if files.plain(child) then Vector(relative.replaceAll("\\d{4}-\\d{2}-\\d{2}", "DAY"))
        else Vector(s"$relative/") ++ visit(child)
      }
    visit(top).sorted
