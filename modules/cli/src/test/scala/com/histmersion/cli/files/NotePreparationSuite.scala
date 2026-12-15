package com.histmersion
package cli.files

import api.kernel.operation.{Command, Projection}
import api.library.{LibraryOperations, SourceFiles}
import cli.ProjectionFiles
import cli.kernel.{Exit, Fields, Shell, Transport}
import kernel.boundary.cli.NewtypeCli.spelled
import util.console.Console
import util.storage.{Content, Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class NotePreparationSuite extends FunSuite:
  private def catalogue = SourceFiles(Projection.Note.Size(8L))
  private def settings = catalogue.projection(LibraryOperations.ImportSource).flatMap(_.files) match
    case Some(Projection.Files.Import(_, note, _, _, _)) => note.input.local.getOrElse(fail("no local preparation"))
    case _                                               => fail("no file projection")

  private def written(files: Files, path: Key, text: String): Unit =
    assert(files.write(path, Content.utf8(text)).isRight)

  test("the generated source command sends local YAML body and sibling images without host paths"):
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      written(
        files,
        Key("wiki/sources/zq_note.md"),
        "\ufeff---\ncitekey: zq_other\ntitle: Note\nmd_path: 'md/scan/paper.md'\n---\nNotes.\n"
      )
      written(files, Key("md/scan/paper.md"), "# Note\n![Map](figures/a%20b.png)\n")
      written(files, Key("md/scan/figures/a b.png"), "image")
      written(files, Key("md/scan/figures/empty.png"), "")
      written(files, Key("md/scan/figures/large.png"), "123456789")
      written(files, Key("md/scan/figures/readme.txt"), "ignored")
      val requests = ArrayBuffer.empty[Transport.Request]
      val transport = Transport.scripted { request =>
        requests += request
        Right(if request.url.toString.endsWith("/api/commands") then
          Transport
            .Answer(200, writeToString(Command.Listing(Vector(catalogue.command(LibraryOperations.ImportSource)))))
        else Transport.Answer(200, """{"imported":1,"skipped":[],"failed":[]}"""))
      }
      given Console = new Console:
        def line(text: String): Unit = ()
        def problem(text: String): Unit = fail(text)
      assertEquals(
        Shell(
          transport,
          Shell.Reach(server = Some("http://localhost:1"), key = None),
          Shell.Rendering.raw,
          ProjectionFiles()
        )
          .run(Vector("import", files.path(Key("wiki/sources")).spelled)),
        Exit.Done
      )
      val request = requests.last
      assertEquals(request.url.toString, "http://localhost:1/api/sources/import")
      val body = Fields.decoded(request.body.getOrElse(fail("no request body"))).getOrElse(fail("invalid JSON"))
      assertEquals(Fields.at(body, Vector("body")).flatMap(_.asString), Some("# Note\n![Map](figures/a%20b.png)\n"))
      assertEquals(Fields.at(body, Vector("kind")), None)
      assertEquals(Fields.at(body, Vector("strict")), None)
      assertEquals(Fields.at(body, Vector("force")).flatMap(_.asBoolean), Some(false))
      val figures = Fields.at(body, Vector("figures")).flatMap(_.asArray).toVector.flatten
      assertEquals(figures.size, 1)
      assertEquals(Fields.at(figures.head, Vector("name")).flatMap(_.asString), Some("a b.png"))
      assertEquals(Fields.at(figures.head, Vector("base64")).flatMap(_.asString), Some("aW1hZ2U="))
      assert(!request.body.exists(_.contains(files.path(Key.Root).spelled)))
      assertEquals(
        Shell(
          transport,
          Shell.Reach(server = Some("http://localhost:1"), key = None),
          Shell.Rendering.raw,
          ProjectionFiles()
        )
          .run(Vector("import", files.path(Key("wiki/sources/zq_note.md")).spelled, "--force")),
        Exit.Done
      )
      val forced = Fields.decoded(requests.last.body.getOrElse(fail("no request body"))).getOrElse(fail("invalid JSON"))
      assertEquals(Fields.at(forced, Vector("force")).flatMap(_.asBoolean), Some(true))
    }
    assert(result.isRight, result.toString)

  test("an explicit import body retains the direct HTTP command without reading local files"):
    val requests = ArrayBuffer.empty[Transport.Request]
    val transport = Transport.scripted { request =>
      requests += request
      Right(if request.url.toString.endsWith("/api/commands") then
        Transport.Answer(200, writeToString(Command.Listing(Vector(catalogue.command(LibraryOperations.ImportSource)))))
      else Transport.Answer(200, """{"imported":1,"skipped":[],"failed":[]}"""))
    }
    given Console = new Console:
      def line(text: String): Unit = ()
      def problem(text: String): Unit = fail(text)
    val body = """{"text":"---\\n---\\nNotes."}"""
    assertEquals(
      Shell(transport, Shell.Reach(server = Some("http://localhost:1"), key = None), Shell.Rendering.raw)
        .run(Vector("import", "--body", body)),
      Exit.Done
    )
    assertEquals(requests.last.body, Some(body))
    assertEquals(requests.size, 2)

  test("front matter identity selects fallback figures and missing body files remain optional"):
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      written(files, Key("wiki/sources/zq_note.md"), "---\ncitekey: zq_other\n---\nNotes.")
      written(files, Key("md/zq_other/figures/map.png"), "image")
      val path = files.path(Key("wiki/sources/zq_note.md")).spelled
      val prepared = ProjectionFiles().note(path, Some(settings)).getOrElse(fail("no prepared note"))
      assertEquals(prepared.fields.map(_._1), Vector("figures"))
      assertEquals(prepared.fields.head._2.asArray.map(_.size), Some(1))
      written(files, Key("wiki/sources/zq_note.md"), "---\nmd_path: md/absent/paper.md\n---\nNotes.")
      val missing = ProjectionFiles().note(path, Some(settings)).getOrElse(fail("missing body was required"))
      assertEquals(missing.fields.flatMap(_._2.asArray).map(_.size), Vector(0))
    }
    assert(result.isRight, result.toString)

  test("relative paths refuse traversal and absolute paths before reading outside the corpus"):
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      Vector("../paper.md", "/paper.md", "md/../paper.md").foreach { relative =>
        written(files, Key("wiki/sources/zq_note.md"), s"---\nmd_path: '$relative'\n---\nNotes.")
        assertEquals(
          ProjectionFiles().note(files.path(Key("wiki/sources/zq_note.md")).spelled, Some(settings)),
          Left("invalid relative note path")
        )
      }
    }
    assert(result.isRight, result.toString)
