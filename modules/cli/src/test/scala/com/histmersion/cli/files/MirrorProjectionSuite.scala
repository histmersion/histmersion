package com.histmersion
package cli.files

import api.data.mirror.MirrorOperations
import api.kernel.operation.Command
import cli.ProjectionFiles
import cli.kernel.{Exit, Shell, Transport}
import kernel.boundary.cli.NewtypeCli.spelled
import util.console.Console
import util.storage.{Content, Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class MirrorProjectionSuite extends FunSuite:
  private val index =
    """{"files":[{"name":"sources","record":"zzalpha","path":"sources/zzalpha.md"},""" +
      """{"name":"articles","record":"zz_storm","path":"concept/zz_storm.md"}],"prune":["sources/zzold.md"]}"""

  private def exported(arguments: Vector[String], answer: String, metaDir: Option[Key] = None)(
      check: (Files, Vector[String]) => Unit
  ): Unit =
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      assert(files.write(Key("mirror/sources/zzold.md"), Content.utf8("old")).isRight)
      assert(files.write(Key("mirror/sources/unrelated.md"), Content.utf8("kept")).isRight)
      val requests = ArrayBuffer.empty[String]
      val transport = Transport.scripted { request =>
        val url = request.url.toString
        requests += url
        Right(
          if url.endsWith("/api/commands") then
            Transport.Answer(
              200,
              writeToString(
                Command.Listing(
                  Vector(
                    MirrorOperations.command(MirrorOperations.Index),
                    MirrorOperations.command(MirrorOperations.Note)
                  )
                )
              )
            )
          else if url.contains("/api/mirror/sources/zzalpha") then Transport.Answer(200, "alpha note")
          else if url.contains("/api/mirror/articles/zz_storm") then Transport.Answer(200, "storm note")
          else if url.contains("/api/mirror/meta/TASKS") then Transport.Answer(200, "tasks file")
          else Transport.Answer(200, answer)
        )
      }
      given Console = new Console:
        def line(text: String): Unit =
          val _ = text
        def problem(text: String): Unit = fail(text)
      val exit = Shell(
        transport,
        Shell.Reach(server = Some("http://localhost:1"), key = None),
        Shell.Rendering.raw,
        ProjectionFiles()
      ).run(
        Vector("export", files.path(Key("mirror")).spelled) ++ arguments ++ metaDir.toVector.flatMap(key =>
          Vector("--meta-dir", files.path(key).spelled)
        )
      )
      assertEquals(exit, Exit.Done)
      check(files, requests.toVector)
    }
    assert(result.isRight, result.toString)

  test("export writes every indexed note where the server places it and prunes only the known old names"):
    exported(Vector.empty, index) { (files, requests) =>
      assertEquals(files.read(Key("mirror/sources/zzalpha.md")).map(_.text), Right("alpha note"))
      assertEquals(files.read(Key("mirror/concept/zz_storm.md")).map(_.text), Right("storm note"))
      assert(!files.exists(Key("mirror/sources/zzold.md")))
      assertEquals(files.read(Key("mirror/sources/unrelated.md")).map(_.text), Right("kept"))
      assert(requests.exists(_.endsWith("/api/mirror")), requests)
    }

  test("a restricted export asks the server for the named records and removes nothing it was not told to"):
    val restricted = """{"files":[{"name":"sources","record":"zzalpha","path":"sources/zzalpha.md"}],"prune":[]}"""
    exported(Vector("--only", "zzalpha"), restricted) { (files, requests) =>
      assertEquals(files.read(Key("mirror/sources/zzalpha.md")).map(_.text), Right("alpha note"))
      assert(files.exists(Key("mirror/sources/zzold.md")))
      assert(requests.exists(_.endsWith("/api/mirror?only=zzalpha")), requests)
    }

  private def withMeta: String =
    """{"files":[{"name":"sources","record":"zzalpha","path":"sources/zzalpha.md"},""" +
      """{"name":"meta","record":"TASKS","path":"meta/TASKS.md"}],"prune":[]}"""

  test("the meta files go to meta/ by default and to --meta-dir when given, which the server never sees"):
    exported(Vector.empty, withMeta) { (files, _) =>
      assertEquals(files.read(Key("mirror/meta/TASKS.md")).map(_.text), Right("tasks file"))
    }
    exported(Vector.empty, withMeta, Some(Key("bookkeeping"))) { (files, requests) =>
      assertEquals(files.read(Key("bookkeeping/TASKS.md")).map(_.text), Right("tasks file"))
      assert(!files.exists(Key("mirror/meta/TASKS.md")))
      assertEquals(files.read(Key("mirror/sources/zzalpha.md")).map(_.text), Right("alpha note"))
      assert(requests.exists(_.endsWith("/api/mirror")), requests)
    }

  test("--no-meta writes the notes and leaves the meta files out"):
    exported(Vector("--no-meta"), withMeta) { (files, requests) =>
      assertEquals(files.read(Key("mirror/sources/zzalpha.md")).map(_.text), Right("alpha note"))
      assert(!files.exists(Key("mirror/meta/TASKS.md")))
      assert(!requests.exists(_.contains("/api/mirror/meta/")), requests)
      assert(requests.exists(_.endsWith("/api/mirror")), requests)
    }

  test("export's usage names the meta options as master's did"):
    val usage = Shell.usage(MirrorOperations.command(MirrorOperations.Index))
    assert(usage.contains("[--meta-dir <directory>] [--no-meta]"), usage)
