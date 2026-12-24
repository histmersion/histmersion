package com.histmersion
package api.kernel.operation

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite
import sttp.tapir.{path, query, stringBody}

final class CommandSuite extends FunSuite:
  final case class New(text: String) derives KindlingsJsonValueCodec, KindlingsSchema

  private def edit: Operation[(String, Option[Int], String), Unit] =
    Operation(
      id = Operation.Id("note_edit"),
      summary = Operation.Summary("edit a note"),
      surfaces = Surfaces.All,
      exchange = Exchange.patch(
        Input.triple(
          Input.capture(path[String]("id")).at("api", "notes"),
          Input.query(query[Option[Int]]("limit").description("how many")),
          Input.body(stringBody)
        ),
        Output.empty
      )
    )

  test("an operation's id gives the command its words"):
    assertEquals(Command.Word.of(Operation.Id("note_edit")), Vector(Command.Word("note"), Command.Word("edit")))
    assertEquals(Command.Word.of(Operation.Id("version")), Vector(Command.Word("version")))

  test("the request a command sends is read from the operation's endpoint"):
    assertEquals(
      Command.of(edit, Vector(Command.Word("notes"), Command.Word("edit")), Permission.Name("personal.write")),
      Command(
        words = Vector(Command.Word("notes"), Command.Word("edit")),
        summary = Operation.Summary("edit a note"),
        permission = Permission.Name("personal.write"),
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
        body = Command.Body.Text
      )
    )

  test("a json body is a json body, a string body a text one"):
    val posted = Operation(
      id = Operation.Id("note_add"),
      summary = Operation.Summary("add a note"),
      surfaces = Surfaces.All,
      exchange = Exchange.post(Input.body(Operation.json[New]).at("api", "notes"), Output.empty)
    )
    assertEquals(
      Command.of(posted, Vector(Command.Word("note"), Command.Word("add")), Permission.Name("personal.write")).body,
      Command.Body.Json
    )
    assertEquals(
      Command.of(edit, Vector(Command.Word("note"), Command.Word("edit")), Permission.Name("personal.write")).body,
      Command.Body.Text
    )

  test("a listing reads back as it was written"):
    val listing = Command.Listing(
      Vector(Command.of(edit, Command.Word.of(Operation.Id("note_edit")), Permission.Name("personal.write")))
    )
    val written = writeToString(listing)
    assertEquals(readFromString[Command.Listing](written), listing)
    assert(written.contains(""""method":"PATCH""""), written)
    assert(written.contains(""""role":"capture""""), written)
    assert(written.contains(""""permission":"personal.write""""), written)

  test("a listing keeps the commands whose permission is held, in their order"):
    val write = Command.of(edit, Command.Word.of(Operation.Id("note_edit")), Permission.Name("personal.write"))
    val read = Command.of(edit, Command.Word.of(Operation.Id("notes")), Permission.Name("personal.read"))
    val listing = Command.Listing(Vector(write, read))
    assertEquals(listing.permitted(Set(Permission.Name("personal.read"))), Command.Listing(Vector(read)))
    assertEquals(
      listing.permitted(Set(Permission.Name("personal.read"), Permission.Name("personal.write"))),
      listing
    )
    assertEquals(listing.permitted(Set.empty), Command.Listing(Vector.empty))

  test("a listing names every command its words give to more than one operation"):
    def command(words: Command.Word*): Command = Command.of(edit, words.toVector, Permission.Name("personal.read"))
    val notes = Command.Word("notes")
    val note = Command.Word("note")
    val edited = Command.Word("edit")
    val events = Command.Word("events")
    val catalogues = Command.Word("catalogues")
    val backup = Command.Word("backup")
    val distinct = Command.Listing(Vector(command(notes), command(notes, edited), command(note, edited)))
    assertEquals(distinct.clashes, Vector.empty)
    val clashing = Command.Listing(
      Vector(command(events, catalogues), command(notes), command(events, catalogues), command(backup), command(backup))
    )
    assertEquals(clashing.clashes, Vector(Vector(backup), Vector(events, catalogues)))

  test("the operations callable are those whose permission is held, in their order"):
    val requirements = Operation.Requirements(
      Vector(
        Operation.Requirement(Operation.Id("notes"), Permission.Name("personal.read")),
        Operation.Requirement(Operation.Id("note_edit"), Permission.Name("personal.write")),
        Operation.Requirement(Operation.Id("version"), Permission.Name("instance.read"))
      )
    )
    assertEquals(
      requirements.callable(Set(Permission.Name("instance.read"), Permission.Name("personal.read"))),
      Vector(Operation.Id("notes"), Operation.Id("version"))
    )
    assertEquals(requirements.callable(Set.empty), Vector.empty)
