package com.histmersion
package cli.kernel

import api.kernel.operation.Command
import api.kernel.operation.Operation
import api.kernel.operation.Permission

import munit.FunSuite
import sttp.client4.UriContext

final class InvocationSuite extends FunSuite:
  test("an output JSON switch after the command does not become an HTTP query parameter"):
    val invoked = Invocation.of(listing, Vector("notes", "--json"))
    assertEquals(invoked.map(_.output), Right(Invocation.Output.Json))
    assertEquals(invoked.map(_.query), Right(Vector.empty))
    assert(Invocation.of(listing, Vector("notes", "--json=maybe")).isLeft)

  private def segment(kind: Command.Segment.Role, text: Command.Segment.Text): Command.Segment =
    Command.Segment(kind, text)

  private def edit: Command = Command(
    words = Vector(Command.Word("notes"), Command.Word("edit")),
    summary = Operation.Summary("edit a note"),
    permission = Permission.Name("personal.write"),
    method = Command.Method.Patch,
    path = Vector(
      segment(Command.Segment.Role.Fixed, Command.Segment.Text("api")),
      segment(Command.Segment.Role.Fixed, Command.Segment.Text("notes")),
      segment(Command.Segment.Role.Capture, Command.Segment.Text("id"))
    ),
    parameters = Vector(
      Command.Parameter(
        name = Command.Parameter.Name("mode"),
        presence = Command.Parameter.Presence.Required,
        about = None
      )
    ),
    body = Command.Body.Json
  )

  private def notes: Command = Command(
    words = Vector(Command.Word("notes")),
    summary = Operation.Summary("the notes"),
    permission = Permission.Name("personal.read"),
    method = Command.Method.Get,
    path = Vector(
      segment(Command.Segment.Role.Fixed, Command.Segment.Text("api")),
      segment(Command.Segment.Role.Fixed, Command.Segment.Text("notes"))
    ),
    parameters = Vector.empty,
    body = Command.Body.Empty
  )

  private def listing: Command.Listing = Command.Listing(Vector(notes, edit))

  test("the longest command whose words lead the arguments is invoked, its inputs filled in"):
    val invoked = Invocation.of(listing, Vector("notes", "edit", "a b", "--mode=fast", "--body", "{}"))
    assertEquals(invoked.map(_.command), Right(edit))
    assertEquals(
      invoked.map(_.url(uri"http://127.0.0.1:1").toString),
      Right("http://127.0.0.1:1/api/notes/a%20b?mode=fast")
    )
    assertEquals(invoked.map(_.body), Right(Some("{}")))

  test("a command with no inputs is invoked by its words alone"):
    assertEquals(Invocation.of(listing, Vector("notes")).map(_.command), Right(notes))

  test("what a command lacks or does not take is said, every problem kept"):
    assertEquals(
      Invocation.of(listing, Vector("notes", "edit", "--colour", "red")).left.map(_.map(_.sentence)),
      Left(Vector("the command needs its id", "the command has no option --colour", "the command needs --mode"))
    )
    assertEquals(
      Invocation.of(listing, Vector("notes", "extra", "--body", "{}")).left.map(_.map(_.sentence)),
      Left(Vector("the command takes no argument 'extra'", "the command takes no --body"))
    )
    assertEquals(
      Invocation.of(listing, Vector("bookmarks", "list")).left.map(_.map(_.sentence)),
      Left(Vector("no command 'bookmarks list': histmersion --help lists them"))
    )
    assertEquals(
      Invocation.of(listing, Vector("notes", "edit", "x", "--mode")).left.map(_.map(_.sentence)),
      Left(Vector("--mode needs a value", "the command needs --mode"))
    )
