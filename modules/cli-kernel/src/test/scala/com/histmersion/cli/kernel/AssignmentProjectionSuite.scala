package com.histmersion
package cli.kernel

import api.kernel.operation.{Command, Operation, Permission, Projection}

import munit.FunSuite

final class AssignmentProjectionSuite extends FunSuite:
  private inline def name(inline text: String): Command.Parameter.Name = Command.Parameter.Name(text)
  private def command: Command = Command(
    words = Vector(Command.Word("mapped")),
    summary = Operation.Summary("map repeated assignments"),
    permission = Permission.Name("research.write"),
    method = Command.Method.Post,
    path = Vector(Command.Segment(Command.Segment.Role.Fixed, Command.Segment.Text("mapped"))),
    parameters = Vector.empty,
    body = Command.Body.Json,
    projection = Some(
      Projection(
        confirmation = None,
        job = None,
        assignments = Vector(
          Projection.Assignment(
            option = name("assign"),
            path = Vector(name("choices")),
            key = name("name"),
            value = name("reference")
          )
        )
      )
    )
  )

  private def project(arguments: Vector[String]): Either[String, Invocation] =
    Invocation
      .of(Command.Listing(Vector(command)), Vector("mapped") ++ arguments)
      .left
      .map(_.map(_.sentence).mkString("; "))
      .flatMap(Fields.projected(_, FileAccess.unavailable))

  test("repeated assignments retain order, declared field names and everything after the first equals sign"):
    val projected = project(Vector("--assign", " reader = first > second=literal ", "--assign", "writer=third"))
      .fold(fail(_), identity)
    val actual = Fields.decoded(projected.body.getOrElse(fail("body"))).fold(fail(_), identity)
    val expected = Fields
      .decoded(
        """{"choices":[{"name":"reader","reference":"first > second=literal"},{"name":"writer","reference":"third"}]}"""
      )
      .fold(fail(_), identity)
    assertEquals(actual, expected)
    assertEquals(projected.query, Vector.empty)

  test("an explicit assignment list replaces a baseline list and retains unrelated fields"):
    val projected = project(
      Vector("--body", """{"choices":[{"name":"old","reference":"old"}],"kept":7}""", "--assign", "new=current")
    ).fold(fail(_), identity)
    val actual = Fields.decoded(projected.body.getOrElse(fail("body"))).fold(fail(_), identity)
    val expected = Fields
      .decoded("""{"choices":[{"name":"new","reference":"current"}],"kept":7}""")
      .fold(fail(_), identity)
    assertEquals(actual.asObject.map(_.fields.toMap), expected.asObject.map(_.fields.toMap))

  test("missing keys, values and separators refuse with the declared assignment names"):
    Vector("reader", "=model", "reader=", " = ").foreach { value =>
      assertEquals(project(Vector("--assign", value)), Left("--assign: not <name>=<reference>"))
    }
