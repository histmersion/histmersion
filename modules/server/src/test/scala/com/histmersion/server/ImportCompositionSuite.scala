package com.histmersion
package server

import kernel.boundary.json.NewtypeJson.given
import util.database.TestDatabase
import util.storage.{Files, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.{Assertions, FunSuite}
import sttp.model.Method

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.Duration

final class ImportCompositionSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  test("whole then since equals a final whole import, and every import is idempotent"):
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    def checked(answer: DataWorkHarness.Exchange): Vector[Byte] =
      assertEquals(answer.status, 200, answer.text)
      answer.body
    val (first, whole, since) = TestDatabase.scratch("m8_import_law_source") { settings =>
      Files
        .temporary(Location.Scratch) {
          val installed = DataWorkHarness.installed(summon[Files], settings, Vector("init.auto = false"), clock)
          val exported = Vector.newBuilder[Vector[Byte]]
          val exit = DataWorkHarness.production(
            installed.context,
            send =>
              def put(key: String, title: String): Unit =
                val _ = checked(
                  send(
                    DataWorkHarness.Call.json(
                      Method.PUT,
                      s"/api/sources/$key",
                      s"""{"title":"$title","authors":["Writer $key"],"year":2001,"body":${writeToString(
                          s"# $title\n\nText for $key."
                        )},"findings":[{"claim":"walls","periodStart":-1500,"periodEnd":-1400}]}"""
                    )
                  )
                )
              put(key = "law2001_walls", title = "First")
              put(key = "law2000_gone", title = "Gone")
              val _ = checked(
                send(
                  DataWorkHarness.Call.json(
                    Method.POST,
                    "/api/places",
                    """{"id":"law_place","label":"Walls","kind":"site","lon":34.0,"lat":40.0,"source":"law fixture"}"""
                  )
                )
              )
              val _ = checked(
                send(
                  DataWorkHarness.Call.json(
                    Method.PUT,
                    "/api/events/law_event",
                    """{"label":"A battle","kind":"battle","timeSpan":{"notBefore":-1500,"notAfter":-1400},"placeId":"law_place"}"""
                  )
                )
              )
              val _ = checked(
                send(
                  DataWorkHarness.Call.json(
                    Method.PUT,
                    "/api/articles/law_walls",
                    """{"title":"Walls","kind":"concept","body":"## Overview\n\nSee [[law2001_walls]]."}"""
                  )
                )
              )
              val _ = checked(
                send(
                  DataWorkHarness.Call.json(
                    Method.POST,
                    "/api/sources/law2001_walls/assets",
                    """[{"name":"wall.png","mime":"image/png","base64":"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+j7wAAAABJRU5ErkJggg=="}]"""
                  )
                )
              )
              val _ =
                checked(send(DataWorkHarness.Call.json(Method.POST, "/api/queue/tasks", """{"text":"Check walls"}""")))
              exported += ImportCompositionSuite.exported(send, None)
              val cutoff = moment.get().plusSeconds(1L)
              moment.set(cutoff.plusSeconds(1L))
              put(key = "law2001_walls", title = "Final")
              put(key = "law2002_gate", title = "Gate")
              val _ = checked(
                send(
                  DataWorkHarness.Call.json(
                    Method.PATCH,
                    "/api/articles/law_walls",
                    """{"body":"## Overview\n\nSee [[law2001_walls]] and [[law2002_gate]]."}"""
                  )
                )
              )
              val _ = checked(
                send(
                  DataWorkHarness.Call.json(
                    Method.PATCH,
                    "/api/events/law_event",
                    """{"description":"Updated battle"}"""
                  )
                )
              )
              val _ =
                checked(send(DataWorkHarness.Call.json(Method.POST, "/api/queue/tasks", """{"text":"Check gate"}""")))
              val _ = checked(
                send(
                  DataWorkHarness.Call.json(
                    Method.POST,
                    "/api/sources/law2001_walls/rename",
                    """{"newCitekey":"law2001_tell"}"""
                  )
                )
              )
              val _ = checked(
                send(
                  DataWorkHarness.Call.json(
                    Method.POST,
                    "/api/articles/law_walls/rename",
                    """{"to":"law_tell"}"""
                  )
                )
              )
              val _ = checked(
                send(DataWorkHarness.Call.json(Method.POST, "/api/sources/law2000_gone/delete", """{"apply":true}"""))
              )
              exported += ImportCompositionSuite.exported(send, None)
              exported += ImportCompositionSuite.exported(send, Some(cutoff))
          )
          assertEquals(exit, ServerExit.Stopped)
          val bundles = exported.result()
          (bundles(0), bundles(1), bundles(2))
        }
        .fold(problems => fail(problems.toString), identity)
    }
    def imported(name: String, archives: Vector[Vector[Byte]]): Map[String, Vector[Byte]] =
      TestDatabase.scratch(name) { settings =>
        Files
          .temporary(Location.Scratch) {
            val installed = DataWorkHarness.installed(summon[Files], settings, Vector("init.auto = false"), clock)
            val exported = AtomicReference(Map.empty[String, Vector[Byte]])
            val exit = DataWorkHarness.production(
              installed.context,
              send =>
                archives.foreach { bytes =>
                  val _ = checked(send(DataWorkHarness.Call.bytes(Method.POST, "/api/bundle/import", bytes)))
                  val once = entries(ImportCompositionSuite.exported(send, None))
                  val _ = checked(send(DataWorkHarness.Call.bytes(Method.POST, "/api/bundle/import", bytes)))
                  val twice = entries(ImportCompositionSuite.exported(send, None))
                  assertEquals(twice, once)
                  exported.set(twice)
                }
            )
            assertEquals(exit, ServerExit.Stopped)
            exported.get()
          }
          .fold(problems => fail(problems.toString), identity)
      }
    val incremental = imported(name = "m8_import_law_incremental", archives = Vector(first, since))
    val complete = imported(name = "m8_import_law_whole", archives = Vector(whole))
    assertEquals(incremental.keySet, complete.keySet)
    complete.toVector.sortBy(_._1).foreach { (path, expected) =>
      if path.startsWith("entities/") then
        assertNoDiff(String(incremental(path).toArray, UTF_8), String(expected.toArray, UTF_8), path)
      else assertEquals(incremental(path), expected, path)
    }

  private def entries(bytes: Vector[Byte]): Map[String, Vector[Byte]] =
    BundleListing
      .entries(bytes)
      .filterNot(_.path == "manifest.json")
      .map(entry => entry.path -> entry.data.toVector)
      .toMap

object ImportCompositionSuite:
  def exported(send: DataWorkHarness.Call => DataWorkHarness.Exchange, since: Option[Instant]): Vector[Byte] =
    val path = since.fold("/api/bundle")(time => s"/api/bundle?since=${time.toString}")
    val offered = send(DataWorkHarness.Call.plain(Method.POST, path))
    Assertions.assertEquals(offered.status, 200, offered.text)
    val digest = DataOracle.text(DataOracle.json(offered.text), "sha256")
    val downloaded = send(DataWorkHarness.Call.plain(Method.GET, s"/api/bundles/$digest"))
    Assertions.assertEquals(downloaded.status, 200, downloaded.text)
    downloaded.body
