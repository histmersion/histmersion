package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.TestDatabase
import util.runtime.Scope
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite
import sttp.model.Method

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneOffset}

import scala.concurrent.duration.Duration as ScalaDuration

final class DataTreeReplaySuite extends FunSuite:
  override val munitTimeout: ScalaDuration = ScalaDuration(300, "s")

  private val recordedUrl = "jdbc:postgresql://127.0.0.1:55473/histmersion_recorded_test"

  private def accepted[A](result: Either[?, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def field(json: String, name: String): Option[String] =
    DataOracle.json(json).asObject.flatMap(_(name)).flatMap(_.asString)

  test("data-tree.txt: the files a served run leaves in the data and scratch directories"):
    val (exit, tree) = TestDatabase.scratch("m8_data_tree") { database =>
      accepted(Files.temporary(Location.Scratch) {
        val scratch = summon[Files]
        val _ = accepted(scratch.write(Key("home/.keep"), Content.utf8("")))
        val _ = accepted(scratch.write(Key("tmp/.keep"), Content.utf8("")))
        val root = scratch.path(Key("run")).shown
        val url = database.url.shown
        val settings =
          s"""# the oracle's settings
             |histmersion {
             |  db.url = "$url"
             |  runtime.data-dir = "$root/data"
             |  converter.spool-dir = "$root/spool"
             |  acquire.spool-dir = "$root/acquire-spool"
             |  backups.dir = "$root/backups"
             |  bundles.dir = "$root/bundles"
             |  basemap.dir = "$root/basemap"
             |  agents.runtimes.dir = "$root/data/agents"
             |  limits.search = 5
             |}
             |""".stripMargin
        val _ = accepted(scratch.write(Key("run/config/histmersion.conf"), Content.utf8(settings)))
        val context = SystemContext(
          environment = Map(
            "HISTMERSION_CONFIG_DIR" -> s"$root/config",
            "HISTMERSION_PORT" -> "0",
            "HISTMERSION_DB_USER" -> database.login.shown,
            "HISTMERSION_DB_PASS" -> "",
            "HISTMERSION_CONVERTER_URL" -> "http://127.0.0.1:9",
            "XDG_CACHE_HOME" -> scratch.path(Key("cache")).shown,
            "XDG_DATA_HOME" -> scratch.path(Key("share")).shown
          ),
          userHome = scratch.path(Key("home")).shown,
          temporary = scratch.path(Key("tmp")).shown,
          platform = SystemContext.Platform.Other,
          clock = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC)
        )
        val exit = DataWorkHarness.production(
          context,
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
                "%PDF-1.4 data tree".getBytes(UTF_8).toVector
              )
            )
            assertEquals(upload.status, 202, upload.text)
            val job = field(upload.text, "jobId").getOrElse(fail(upload.text))
            def awaited(left: Int): String =
              val status = send(DataWorkHarness.Call.plain(Method.GET, s"/api/jobs/$job")).text
              val stage = field(status, "status").getOrElse("")
              if stage == "done" || stage == "failed" || left == 0 then status
              else
                Scope.sleep(Duration.ofMillis(100))
                awaited(left - 1)
            val done = awaited(300)
            assert(done.contains("\"done\"") || done.contains("\"failed\""), done)
        )
        val _ = accepted(
          scratch.write(Key("run/acquire-spool/zz_data_tree/paper.pdf"), Content.utf8("%PDF-1.4 spooled"))
        )
        exit -> DataTreeReplaySuite.rendered(scratch, Key("run"), Map(root -> "ROOT", url -> recordedUrl))
      })
    }
    assertEquals(exit, ServerExit.Stopped)
    val expected = DataOracle.resource("data-tree.txt")
    val served = expected.linesIterator.filter(DataTreeReplaySuite.served).toVector
    assertNoDiff(tree, served.map(DataTreeReplaySuite.differing).mkString("", "\n", "\n"))
    val steps =
      DataOracle.steps.filter(step => step.answer == "data-tree.txt" && DataTreeReplaySuite.served(step.heading))
    assertEquals(steps.size, 13)
    val (equal, differing) = steps.partition(step => DataTreeReplaySuite.differing(step.heading) == step.heading)
    assertEquals(differing.map(_.id), Vector("data-tree.txt:37"))
    equal.foreach { step =>
      val line = step.heading + "\n"
      assert(tree.linesIterator.contains(step.heading), step.id)
      assertEquals(DataOracle.replay(step)(line), Right(line), step.id)
    }
    differing.foreach(step => assertEquals(step.status, "notYet", step.id))

object DataTreeReplaySuite:
  def served(line: String): Boolean = !line.drop(2).startsWith("basemap/") || line == "d basemap/"

  def differing(line: String): String =
    if line.startsWith("f spool/") then line.replace(".bin ", ".pdf ") else line

  def rendered(files: Files^, top: Key, replaced: Map[String, String]): String =
    def normalised(text: String): String = replaced.foldLeft(text)((done, pair) => done.replace(pair._1, pair._2))
    def visit(key: Key): Vector[(String, String)] =
      files.list(key).fold(problems => throw IllegalStateException(problems.toString), identity).flatMap { child =>
        val relative = child.shown.stripPrefix(top.shown + "/")
        if files.plain(child) then
          val content = files.read(child).fold(problems => throw IllegalStateException(problems.toString), identity)
          val line =
            if relative.endsWith(".pmtiles") then s"f $relative"
            else if relative.endsWith(".jsonl") then s"f ${relative.replaceAll("\\d{4}-\\d{2}-\\d{2}", "DAY")}"
            else if Vector(".conf", ".bak", ".json").exists(relative.endsWith) then
              s"f $relative ${normalised(content.text).getBytes(UTF_8).length.toString}"
            else s"f $relative ${content.size.toString}"
          Vector(relative -> line)
        else Vector(relative -> s"d $relative/") ++ visit(child)
      }
    visit(top).map(_._2).sortBy(_.drop(2)).mkString("", "\n", "\n")
