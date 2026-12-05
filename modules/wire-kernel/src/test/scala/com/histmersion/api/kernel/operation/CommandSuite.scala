package com.histmersion.api.kernel.operation

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite
import sttp.tapir.{path, query, stringBody, stringToPath}

final class CommandSuite extends FunSuite:
  private def edit: Operation[(String, Option[Int], String), Unit] =
    Operation(
      id = Operation.Id("note_edit"),
      summary = Operation.Summary("edit a note"),
      surfaces = Surfaces.All,
      endpoint = Operation.answering.patch
        .in("api" / "notes" / path[String]("id"))
        .in(query[Option[Int]]("limit").description("how many"))
        .in(stringBody)
    )

  test("an operation's id gives the command its words"):
    assertEquals(Command.Word.of(Operation.Id("note_edit")), Vector(Command.Word("note"), Command.Word("edit")))
    assertEquals(Command.Word.of(Operation.Id("version")), Vector(Command.Word("version")))

  test("the request a command sends is read from the operation's endpoint"):
    assertEquals(
      Command.of(edit, Vector(Command.Word("notes"), Command.Word("edit"))),
      Command(
        words = Vector(Command.Word("notes"), Command.Word("edit")),
        summary = Operation.Summary("edit a note"),
        method = Command.Method.Patch,
        path = Vector(
          Command.Segment(Command.Segment.Role.Fixed, Command.Segment.Text("api")),
          Command.Segment(Command.Segment.Role.Fixed, Command.Segment.Text("notes")),
          Command.Segment(Command.Segment.Role.Capture, Command.Segment.Text("id"))
        ),
        parameters = Vector(
          Command.Parameter(
            name = Command.Parameter.Name("limit"),
            presence = Command.Parameter.Presence.Optional,
            about = Some(Command.Parameter.About("how many"))
          )
        ),
        body = Command.Body.Json
      )
    )

  test("a listing reads back as it was written"):
    val listing = Command.Listing(Vector(Command.of(edit, Command.Word.of(Operation.Id("note_edit")))))
    val written = writeToString(listing)
    assertEquals(readFromString[Command.Listing](written), listing)
    assert(written.contains(""""method":"PATCH""""), written)
    assert(written.contains(""""role":"capture""""), written)
