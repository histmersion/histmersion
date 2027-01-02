package com.histmersion
package cli.files

import api.kernel.operation.Command
import api.research.articles.ArticleOperations
import cli.{CatalogueRendering, ProjectionFiles}
import cli.kernel.{Exit, Fields, Shell, Transport}
import kernel.boundary.cli.NewtypeCli.spelled
import util.console.Console
import util.storage.{Content, Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import java.time.Instant
import java.util.Locale

import scala.collection.mutable.ArrayBuffer
import scala.io.{Codec, Source}

final class ArticleFilesSuite extends FunSuite:
  final private class Recorded extends Console:
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text

  private def commands: Command.Listing = Command.Listing(
    ArticleOperations.operations.map(declared => ArticleOperations.command(declared.declared))
  )

  private def success: Transport.Answer =
    Transport.Answer(200, """{"imported":1,"skipped":[],"failed":[],"edgesResolved":0}""")

  private def temporary(use: Files^ => Unit): Unit =
    val result = Files.temporary(Location.Scratch)(use(summon[Files]))
    assert(result.isRight, result.toString)

  private def write(files: Files^, key: Key, text: String): String =
    assert(files.write(key, Content.utf8(text)).isRight)
    files.path(key).spelled

  private def run(
      arguments: Vector[String],
      requests: ArrayBuffer[Transport.Request],
      answer: Transport.Request -> Transport.Answer,
      listing: Command.Listing = commands
  ): (Exit, Recorded) =
    val recorded = Recorded()
    val transport = Transport.scripted { request =>
      requests += request
      Right(if request.url.toString.endsWith("/commands") then Transport.Answer(200, writeToString(listing))
      else answer(request))
    }
    val exit = Shell(
      transport,
      Shell.Reach(server = Some("http://localhost:1"), key = Some("key")),
      CatalogueRendering.every,
      ProjectionFiles()
    ).run(arguments)(using recorded)
    (exit, recorded)

  private def json(request: Transport.Request): Json =
    Fields.decoded(request.body.getOrElse(fail("no body"))).getOrElse(fail("invalid body"))

  private def text(json: Json, path: String*): Option[String] = Fields.at(json, path.toVector).flatMap(_.asString)

  test("single put imports a note with force, mtime, kind and strict then lints its frontmatter slug"):
    temporary { files =>
      val note = "---\nslug: declared_slug\ntype: myth\n---\n\n# Title\n"
      val path = write(files, Key("concepts/file_slug.md"), note)
      val instant = Instant.parse("2020-01-02T03:04:05Z")
      assert(files.touch(Key("concepts/file_slug.md"), instant).isRight)
      val requests = ArrayBuffer.empty[Transport.Request]
      val (exit, console) = run(
        Vector("article", "put", path, "--strict", "--kind", "report"),
        requests,
        request =>
          if request.url.toString.endsWith("/import") then success
          else if request.url.toString.endsWith("/note-placement") then
            Transport.Answer(200, """{"slug":"declared_slug","kind":"myth"}""")
          else Transport.Answer(200, """{"subject":"article declared_slug","issues":[],"fixed":[],"text":null}""")
      )
      assertEquals(exit, Exit.Done, console.problems.mkString("\n"))
      assertEquals(requests.size, 4)
      val body = json(requests(1))
      assertEquals(text(body, "text"), Some(note))
      assertEquals(text(body, "slug"), Some("file_slug"))
      assertEquals(text(body, "kind"), Some("report"))
      assertEquals(Fields.at(body, Vector("mtime")).flatMap(_.asNumber).flatMap(_.toLong), Some(instant.toEpochMilli))
      assertEquals(Fields.at(body, Vector("force")).flatMap(_.asBoolean), Some(true))
      assertEquals(Fields.at(body, Vector("strict")).flatMap(_.asBoolean), Some(true))
      assert(requests.last.url.toString.contains("declared_slug"))
      assert(console.lines.exists(_.contains("no formatting problems")))
      assert(requests.forall(_.key.contains("key")))
    }

  test("directory import sorts shallow Markdown paths, skips sources and forwards filename and plural-kind fallbacks"):
    temporary { files =>
      val first = write(files, Key("concepts/a.md"), "---\ntype: report\n---\n# A")
      val top = write(files, Key("index.md"), "---\ntype: index\n---\n# Index")
      val last = write(files, Key("myths/z.md"), "---\n---\n# Z")
      val _ = write(files, Key("sources/source.md"), "ignored")
      val _ = write(files, Key("Sources/other.md"), "ignored")
      val _ = write(files, Key("myths/nested/deep.md"), "ignored")
      val _ = write(files, Key("myths/upper.MD"), "ignored")
      val _ = write(files, Key("other.txt"), "ignored")
      val requests = ArrayBuffer.empty[Transport.Request]
      val (exit, console) = run(Vector("article", "import", files.path(Key.Root).spelled), requests, _ => success)
      assertEquals(exit, Exit.Done, console.problems.mkString("\n"))
      val bodies = requests.drop(1).map(json).toVector
      assertEquals(bodies.map(body => text(body, "slug")), Vector(Some("a"), Some("index"), Some("z")))
      val rootKind = ProjectionFiles().read(top).toOption.map(_.parent.toLowerCase(Locale.ROOT))
      assertEquals(bodies.map(body => text(body, "kind")), Vector(Some("concept"), rootKind, Some("myth")))
      assert(bodies.forall(body => Fields.at(body, Vector("force")).flatMap(_.asBoolean).contains(false)))
      assertEquals(console.lines.take(3).toVector, Vector(s"1/3 $first", s"2/3 $top", s"3/3 $last"))
      assert(console.lines.last.contains("imported 3, skipped 0 (newer in DB), failed 0"))
    }

  test("directory force and partial failures preserve progress and report imported, skipped and failed"):
    temporary { files =>
      Vector("a.md", "b.md", "c.md", "d.md").foreach(name =>
        assert(
          ProjectionFiles()
            .write(directory = files.path(Key.Root).spelled, relative = name, text = "---\n---\n")
            .isRight
        )
      )
      val requests = ArrayBuffer.empty[Transport.Request]
      val (exit, console) = run(
        Vector("article", "import", files.path(Key.Root).spelled, "--force"),
        requests,
        request =>
          text(json(request), "slug") match
            case Some("a") => Transport.Answer(500, "bad a")
            case Some("b") => Transport.Answer(200, """{"imported":0,"skipped":["b"],"failed":[],"edgesResolved":0}""")
            case Some("c") =>
              Transport.Answer(200, """{"imported":0,"skipped":[],"failed":["bad c"],"edgesResolved":0}""")
            case _ => success
      )
      assertEquals(exit, Exit.Done)
      assertEquals(requests.size, 5)
      assert(
        requests
          .drop(1)
          .forall(request => Fields.at(json(request), Vector("force")).flatMap(_.asBoolean).contains(true))
      )
      assert(console.lines.exists(_.contains("imported 1, skipped 1 (newer in DB), failed 2")))
      assert(console.problems.exists(_.contains("bad a")))
      assert(console.problems.exists(_.contains("bad c")))
    }

  test("a missing file or directory is a usage error without a write request"):
    temporary { files =>
      Vector(
        Vector("article", "put", files.path(Key("absent.md")).spelled),
        Vector("article", "import", files.path(Key("absent")).spelled)
      ).foreach { arguments =>
        val requests = ArrayBuffer.empty[Transport.Request]
        assertEquals(run(arguments, requests, _ => success)._1, Exit.Usage)
        assertEquals(requests.size, 1)
      }
    }

  test("export writes each response verbatim to its kind and slug and continues after a failure"):
    temporary { files =>
      val requests = ArrayBuffer.empty[Transport.Request]
      val one = "---\ntype: concept\nslug: first\n---\n\n# First\n"
      val last = "---\ntype: 'myth'\nslug: last\n---\n\n# Last\n"
      val directory = files.path(Key("export")).spelled
      val (exit, console) = run(
        Vector("article", "export", directory),
        requests,
        request =>
          request.url.toString match
            case url if url.endsWith("/article-slugs") => Transport.Answer(200, "[\"first\",\"bad\",\"last\"]")
            case url if url.contains("/first?")        => Transport.Answer(200, """{"article":{"kind":"concept"}}""")
            case url if url.contains("/last?")         => Transport.Answer(200, """{"article":{"kind":"myth"}}""")
            case url if url.contains("/first/")        => Transport.Answer(200, one)
            case url if url.contains("/last/")         => Transport.Answer(200, last)
            case _                                     => Transport.Answer(500, "bad export")
      )
      assertEquals(exit, Exit.Refused, console.lines.mkString("\n"))
      assertEquals(requests.size, 7)
      assertEquals(files.read(Key("export/concept/first.md")).map(_.text).toOption, Some(one))
      assertEquals(files.read(Key("export/myth/last.md")).map(_.text).toOption, Some(last))
      assert(console.lines.last.contains("exported 2 article(s)"))
    }

  test("an empty export creates its destination directory"):
    temporary { files =>
      val requests = ArrayBuffer.empty[Transport.Request]
      val directory = files.path(Key("empty")).spelled
      val (exit, _) = run(Vector("article", "export", directory), requests, _ => Transport.Answer(200, "[]"))
      assertEquals(exit, Exit.Done)
      assertEquals(ProjectionFiles().notes(directory, Set.empty), Right(Vector.empty))
    }

  test("the generated help exposes file positions and all patch and check options"):
    val put = Shell.usage(ArticleOperations.command(ArticleOperations.PutArticle))
    assert(put.startsWith("article put <file.md>"))
    assert(put.contains("[--strict]"))
    assert(Shell.usage(ArticleOperations.command(ArticleOperations.ExportArticle)).startsWith("article export <dir>"))
    val patch = Shell.usage(ArticleOperations.command(ArticleOperations.PatchArticle))
    Vector("body-file", "append-file", "tags-add", "filter-period", "reason", "critique-reason", "patch", "json")
      .foreach(name => assert(patch.contains(s"--$name")))
    val check = Shell.usage(ArticleOperations.command(ArticleOperations.CheckDraft))
    assert(check.contains("--edits-file"))
    assert(check.contains("--body-file"))

  test("the five captured master mirror notes round-trip through the CLI tree file by file"):
    val paths = Vector(
      "concept/zr_copper.md",
      "concept/zr_tin.md",
      "concept/zr_walls.md",
      "myth/zr_harbour.md",
      "timeline/zr_kings.md"
    )
    val notes: Vector[(String, String)] = paths.map { path =>
      val source = Source.fromResource(s"notes/$path")(using Codec.UTF8)
      val text = try source.mkString
      finally source.close()
      path -> text
    }
    val slugs: Vector[String] = paths.map(_.split('/').lastOption.getOrElse(fail("no filename")).stripSuffix(".md"))
    temporary { files =>
      val requests = ArrayBuffer.empty[Transport.Request]
      val directory = files.path(Key("export")).spelled
      val (exported, console) = run(
        Vector("article", "export", directory),
        requests,
        request =>
          if request.url.toString.endsWith("/article-slugs") then
            Transport.Answer(200, writeToString(Json.fromValues(slugs.map(Json.fromString))))
          else
            val slug =
              request.url.pathSegments.segments.map(_.v).find(slugs.contains).getOrElse(fail(request.url.toString))
            val (path, note) = notes.find(_._1.endsWith(s"/$slug.md")).getOrElse(fail(slug))
            if request.url.toString.contains("/export") then Transport.Answer(200, note)
            else Transport.Answer(200, s"""{"article":{"kind":"${path.takeWhile(_ != '/')}"}}""")
      )
      assertEquals(exported, Exit.Done, console.problems.mkString("\n"))
      val expected = notes.toMap
      paths.foreach(path =>
        assertEquals(ProjectionFiles().read(s"$directory/$path").map(_.text), Right(expected(path)))
      )
      val imports = ArrayBuffer.empty[Transport.Request]
      assertEquals(run(Vector("article", "import", directory), imports, _ => success)._1, Exit.Done)
      assertEquals(
        imports.drop(1).map(request => text(json(request), "text")).toVector,
        notes.map(pair => Some(pair._2))
      )
      assertEquals(imports.drop(1).map(request => text(json(request), "slug")).toVector, slugs.map(Some(_)))
    }
