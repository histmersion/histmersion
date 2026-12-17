package com.histmersion
package cli.files

import api.kernel.operation.{Command, Projection}
import api.library.{LibraryOperations, SourceFiles}
import api.library.notes.SeedOperations
import api.research.articles.ArticleOperations
import cli.ProjectionFiles
import cli.kernel.{Exit, Shell, Transport}
import kernel.boundary.cli.NewtypeCli.spelled
import util.console.Console
import util.storage.{Content, Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class SeedProjectionSuite extends FunSuite:
  private val report = """{"imported":1,"failed":[],"edgesResolved":0,"skipped":[]}"""

  private def listing: String =
    writeToString(
      Command.Listing(
        Vector(
          SeedOperations.command(SeedOperations.SeedNotes),
          SourceFiles(Projection.Note.Size(1024L)).command(LibraryOperations.ImportSource),
          LibraryOperations.command(LibraryOperations.ResolveEdges),
          ArticleOperations.command(ArticleOperations.ImportArticle)
        )
      )
    )

  private def seeded(arguments: Files => Vector[String])(
      check: (Files, Vector[(String, Option[String])]) => Unit
  ): Unit =
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      val requests = ArrayBuffer.empty[(String, Option[String])]
      val transport = Transport.scripted { request =>
        val url = request.url.toString
        if !url.endsWith("/api/commands") then requests += url -> request.body
        Right(
          if url.endsWith("/api/commands") then Transport.Answer(200, listing)
          else if url.endsWith("/api/edges/resolve") then Transport.Answer(200, """{"resolved":2}""")
          else Transport.Answer(200, report)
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
      ).run(Vector("seed") ++ arguments(files))
      assertEquals(exit, Exit.Done)
      check(files, requests.toVector)
    }
    assert(result.isRight, result.toString)

  test("the seed command reads a folder on this machine through the note imports, unifies edges, then the articles"):
    seeded { files =>
      assert(files.write(Key("wiki/sources/zqalpha.md"), Content.utf8("---\ncitekey: zqalpha\n---\nNotes.")).isRight)
      assert(files.write(Key("wiki/concepts/zq_storm.md"), Content.utf8("---\ntitle: Storm\n---\nText.")).isRight)
      Vector(files.path(Key("wiki")).spelled, "--force")
    } { (_, requests) =>
      assertEquals(
        requests.map(_._1.replaceFirst("^http://localhost:1", "")),
        Vector("/api/sources/import", "/api/edges/resolve", "/api/articles/import")
      )
      assert(requests.head._2.exists(_.contains("\"force\":true")), requests.head.toString)
      assert(requests.head._2.exists(_.contains("zqalpha")), requests.head.toString)
      assert(requests.last._2.exists(_.contains("zq_storm")), requests.last.toString)
    }

  test("a sources folder on this machine is seeded with the folder above it as the articles' root"):
    seeded { files =>
      assert(files.write(Key("wiki/sources/zqalpha.md"), Content.utf8("---\ncitekey: zqalpha\n---\nNotes.")).isRight)
      Vector(files.path(Key("wiki/sources")).spelled)
    } { (_, requests) =>
      assertEquals(
        requests.map(_._1.replaceFirst("^http://localhost:1", "")),
        Vector("/api/sources/import", "/api/edges/resolve")
      )
      assert(!requests.head._2.exists(_.contains("\"force\":true")), requests.head.toString)
    }

  test("a folder this machine does not have is the server's to seed"):
    seeded(_ => Vector("/nowhere/on/this/machine", "--force")) { (_, requests) =>
      assertEquals(requests.map(_._1.replaceFirst("^http://localhost:1", "")), Vector("/api/seed"))
      assertEquals(requests.head._2, Some("""{"dir":"/nowhere/on/this/machine","force":true}"""))
    }

  test("no folder asks the server to seed its whole corpus folder"):
    seeded(_ => Vector("--force")) { (_, requests) =>
      assertEquals(requests.map(_._1.replaceFirst("^http://localhost:1", "")), Vector("/api/seed"))
      assertEquals(requests.head._2, Some("""{"force":true}"""))
    }

  test("the seed command's usage shows its folder as optional, as master's did"):
    assert(
      Shell.usage(SeedOperations.command(SeedOperations.SeedNotes)).startsWith("seed [<dir>] "),
      Shell.usage(SeedOperations.command(SeedOperations.SeedNotes))
    )
