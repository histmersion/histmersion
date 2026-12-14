package com.histmersion
package cli.files

import api.kernel.operation.{Command, Operation, Permission, Projection}
import cli.ProjectionFiles
import cli.kernel.{Exit, Fields, Invocation, Shell, Transport}
import kernel.boundary.cli.NewtypeCli.spelled
import util.console.Console
import util.storage.{Content, Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class ProjectionSuite extends FunSuite:
  private def destination: Command = Command(
    words = Vector(Command.Word("document"), Command.Word("restore")),
    summary = Operation.Summary("restore one document"),
    permission = Permission.Name("document.write"),
    method = Command.Method.Post,
    path = Vector(Command.Segment(Command.Segment.Role.Fixed, Command.Segment.Text("documents"))),
    parameters = Vector.empty,
    body = Command.Body.Json
  )

  test("a file projection from another area uses its declared target and note vocabulary"):
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      assert(files.write(Key("pages/page.md"), Content.utf8("---\n---\n# Page")).isRight)
      val source = Command(
        words = Vector(Command.Word("document"), Command.Word("load")),
        summary = Operation.Summary("load a document file"),
        permission = destination.permission,
        method = Command.Method.Put,
        path = Vector.empty,
        parameters = Vector.empty,
        body = Command.Body.Json,
        projection = Some(
          Projection(
            argument = Some(Command.Parameter.Name("file")),
            files = Some(
              Projection.Files.Import(
                destination.words,
                Projection.Note(
                  kinds = Vector(Command.Parameter.Name("page")),
                  skip = Vector.empty,
                  noun = Command.Parameter.Name("document"),
                  input = Projection.Note.Input(
                    text = Command.Parameter.Name("contents"),
                    slug = Command.Parameter.Name("id"),
                    kind = Command.Parameter.Name("category"),
                    mtime = Command.Parameter.Name("modified"),
                    force = Command.Parameter.Name("replace"),
                    strict = Command.Parameter.Name("strict")
                  ),
                  result = Projection.Note.Result(
                    imported = Command.Parameter.Name("added"),
                    skipped = Command.Parameter.Name("ignored"),
                    failed = Command.Parameter.Name("errors"),
                    slug = Vector.empty
                  )
                ),
                Projection.Mode.Single,
                Vector.empty,
                None
              )
            ),
            confirmation = None,
            job = None
          )
        )
      )
      val requests = ArrayBuffer.empty[Transport.Request]
      val transport = Transport.scripted { request =>
        requests += request
        Right(if request.url.toString.endsWith("/api/commands") then
          Transport.Answer(200, writeToString(Command.Listing(Vector(source, destination))))
        else Transport.Answer(200, """{"added":1,"ignored":[],"errors":[]}"""))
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
      ).run(Vector("document", "load", files.path(Key("pages/page.md")).spelled))
      assertEquals(exit, Exit.Done)
      assertEquals(requests.last.method, Command.Method.Post)
      assertEquals(requests.last.url.toString, "http://localhost:1/documents")
      val body = Fields.decoded(requests.last.body.getOrElse(fail("no body"))).getOrElse(fail("bad body"))
      assertEquals(Fields.at(body, Vector("category")).flatMap(_.asString), Some("page"))
      assertEquals(Fields.at(body, Vector("contents")).flatMap(_.asString), Some("---\n---\n# Page"))
      assertEquals(Fields.at(body, Vector("projection")), None)
    }
    assert(result.isRight, result.toString)

  test("field projections can load files into an arbitrary nested request member"):
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      assert(files.write(Key("attachment.txt"), Content.utf8("exact text\n")).isRight)
      val command = Command(
        words = destination.words,
        summary = destination.summary,
        permission = destination.permission,
        method = destination.method,
        path = destination.path,
        parameters = Vector.empty,
        body = Command.Body.Json,
        projection = Some(
          Projection(
            fields = Vector(
              Projection.Field(
                Command.Parameter.Name("attachment"),
                Vector(Command.Parameter.Name("payload"), Command.Parameter.Name("contents")),
                Projection.Encoding.TextFile
              )
            ),
            confirmation = None,
            job = None
          )
        )
      )
      val asked =
        Invocation(command, Vector.empty, Vector("attachment" -> files.path(Key("attachment.txt")).spelled), None)
      val projected = Fields.projected(asked, ProjectionFiles()).getOrElse(fail("no projection"))
      val body = Fields.decoded(projected.body.getOrElse(fail("no body"))).getOrElse(fail("bad body"))
      assertEquals(Fields.at(body, Vector("payload", "contents")).flatMap(_.asString), Some("exact text\n"))
      assertEquals(projected.query, Vector.empty)
    }
    assert(result.isRight, result.toString)
