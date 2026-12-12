package com.histmersion.api.kernel.operation

import munit.FunSuite
import sttp.tapir.{path, query, stringBody}

final class AskedSuite extends FunSuite:
  final private case class Span(from: Int, to: Int)

  private def edit: Operation[(String, Option[Int], String), Unit] =
    Operation(
      id = Operation.Id("note_edit"),
      summary = Operation.Summary("edit a note"),
      surfaces = Surfaces.All,
      exchange = Exchange.patch(
        Input.triple(
          Input.capture(path[String]("id")).at("api", "notes"),
          Input.query(query[Option[Int]]("limit")),
          Input.body(stringBody)
        ),
        Output.empty
      )
    )

  private def span: Operation[(String, Span), Unit] =
    Operation(
      id = Operation.Id("span"),
      summary = Operation.Summary("a span"),
      surfaces = Surfaces.All,
      exchange = Exchange.get(
        Input.pair(
          Input.capture(path[String]("place")).at("api").followedBy("span"),
          Input
            .pair(Input.query(query[Int]("from")), Input.query(query[Int]("to")))
            .map((from, to) => Span(from = from, to = to))(span => (span.from, span.to))
        ),
        Output.empty
      )
    )

  private def version: Operation[Unit, Unit] =
    Operation(
      Operation.Id("version"),
      Operation.Summary("v"),
      Surfaces.All,
      Exchange.get(Input.empty.at("api"), Output.empty)
    )

  test("what a caller asked reads back as the operation's input, in the endpoint's order"):
    assertEquals(
      Asked(Vector("n1"), Vector("limit" -> "5"), Some("text")).input(edit),
      Some(("n1", Some(5), "text"))
    )
    assertEquals(Asked(Vector("n1"), Vector.empty, Some("")).input(edit), Some(("n1", None, "")))
    assertEquals(Asked(Vector.empty, Vector.empty, None).input(version), Some(()))

  test("a mapped input reads as its record"):
    assertEquals(
      Asked(Vector("knossos"), Vector("to" -> "-1200", "from" -> "-1600"), None).input(span),
      Some(("knossos", Span(from = -1600, to = -1200)))
    )

  test("a capture, a parameter or a body missing or unreadable gives no input"):
    assertEquals(Asked(Vector.empty, Vector.empty, Some("text")).input(edit), None)
    assertEquals(Asked(Vector("n1"), Vector("limit" -> "five"), Some("text")).input(edit), None)
    assertEquals(Asked(Vector("n1"), Vector.empty, None).input(edit), None)
    assertEquals(Asked(Vector("knossos"), Vector("from" -> "-1600"), None).input(span), None)

  test("a capture left over is no input of the operation"):
    assertEquals(Asked(Vector("extra"), Vector.empty, None).input(version), None)
