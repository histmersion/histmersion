package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.{DatabaseSettings, TestDatabase}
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

  private def databaseNow(database: DatabaseSettings): Instant =
    val stamped = BundleImportRows.query(
      database,
      """SELECT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')"""
    )
    Instant.parse(stamped.headOption.getOrElse(fail("the database answered no time")))

  private def field(json: String, name: String): Option[String] =
    DataOracle.json(json).asObject.flatMap(_(name)).flatMap(_.asString)

  test("data-tree.txt: the files a served run leaves in the data and scratch directories"):
    val (exit, tree) = TestDatabase.scratch("m8_data_tree") { database =>
      accepted(Files.temporary(Location.Scratch) {
        val scratch = summon[Files]
        val url = database.url.shown
        val installed = DataWorkHarness.installed(
          scratch,
          database,
          Vector("limits.search = 5"),
          Clock.fixed(databaseNow(database), ZoneOffset.UTC)
        )
        val root = installed.root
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
    val masters = served.map(DataTreeReplaySuite.differing)
    val obtained = tree.linesIterator.toVector
    assertEquals(obtained.filterNot(masters.contains), DataTreeReplaySuite.mountedEmpty)
    assertNoDiff(
      obtained.filterNot(DataTreeReplaySuite.mountedEmpty.contains).mkString("", "\n", "\n"),
      masters.mkString("", "\n", "\n")
    )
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
  def mountedEmpty: Vector[String] = Vector("d data/gazetteer/", "d data/gazetteer/lpf/")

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
