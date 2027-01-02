package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.kernel.problem.{Fault, Outcome}
import kernel.boundary.json.Undeclared
import operations.registry.Undecodable
import util.database.{DatabaseProblem, DatabaseSettings, Schema as DatabaseSchema}

import munit.FunSuite
import sttp.tapir.{FieldName, Schema, SchemaType}

final class SentenceSuite extends FunSuite:
  private def show = Undecodable.Input("show")
  private def limit = Undecodable.Input("limit")
  private def body = Undecodable.Input("body")

  private def said(input: Undecodable.Input, failure: Undecodable.Failure): WireProblem.Text =
    Sentence.undecodable(input, failure)

  test("an unknown word names the input and the words it takes, as master's answer did"):
    val failure = Undecodable.Failure.Unknown(
      sent = Undecodable.Sent("bogus"),
      known = Vector(Undecodable.Sent("all, opened, read"))
    )
    assertEquals(said(show, failure), WireProblem.Text("unknown show 'bogus' (one of: all, opened, read)"))

  test("a query parameter the route does not take is named with the ones it takes"):
    val stray = Undecodable.Input("statu")
    assertEquals(
      said(stray, Undecodable.Failure.Unasked(Vector(Undecodable.Sent("limit"), Undecodable.Sent("status")))),
      WireProblem.Text("unknown query parameter 'statu' — it takes: limit, status")
    )
    assertEquals(
      said(stray, Undecodable.Failure.Unasked(Vector.empty)),
      WireProblem.Text("unknown query parameter 'statu' — it takes none")
    )

  test("a stored value the server cannot read is answered as a fault naming its table and column"):
    val answered =
      UtilAnswers().wire(DatabaseProblem.Unreadable(DatabaseSchema.Table("sources"), DatabaseSchema.Column("period")))
    assertEquals(
      answered,
      WireProblem(
        WireProblem.Group("database"),
        WireProblem.Case("Unreadable"),
        WireProblem.Text("a value stored in sources.period cannot be read; the data needs a repair")
      )
    )

  test("a stored span this version refuses is a conflict naming its table, column and the correction"):
    val problem = DatabaseProblem.UncorrectedSpan(DatabaseSchema.Table("places"), DatabaseSchema.Column("period"))
    assertEquals(problem.outcome, Outcome.Conflict)
    assertEquals(
      UtilAnswers().wire(problem),
      WireProblem(
        WireProblem.Group("database"),
        WireProblem.Case("UncorrectedSpan"),
        WireProblem.Text(
          "a span stored in places.period has a year 0 or a year outside -10000000 to 1000000, which this version " +
            "does not accept; run `histmersion-server --correct-spans` once, then retry"
        )
      )
    )

  test("an unavailable query role is classified without exposing its internal fault"):
    val problem = DatabaseProblem.QueryRoleUnavailable(
      DatabaseSettings.Login("histmersion_query"),
      Fault(Fault.Failure("SQLException"), Some(Fault.Detail("internal provisioning failure")), Fault.Trace.none)
    )
    assertEquals(problem.outcome, Outcome.Unavailable)
    assertEquals(
      UtilAnswers().wire(problem),
      WireProblem(
        WireProblem.Group("query"),
        WireProblem.Case("RoleUnavailable"),
        WireProblem.Text("the read-only query role is unavailable or incompletely provisioned")
      )
    )

  test("every other failure names its input"):
    assertEquals(said(limit, Undecodable.Failure.Missing), WireProblem.Text("limit is required"))
    assertEquals(
      said(limit, Undecodable.Failure.Repeated(Undecodable.Sent("1, 2"))),
      WireProblem.Text("limit '1, 2' is given more than once")
    )
    assertEquals(
      said(limit, Undecodable.Failure.Unreadable(Undecodable.Sent("many"))),
      WireProblem.Text("'many' is not a limit")
    )
    assertEquals(
      said(limit, Undecodable.Failure.Below(sent = Undecodable.Sent("0"), least = Undecodable.Sent("1"))),
      WireProblem.Text("limit 0 is below 1")
    )
    assertEquals(
      said(limit, Undecodable.Failure.Above(sent = Undecodable.Sent("9"), greatest = Undecodable.Sent("5"))),
      WireProblem.Text("limit 9 is above 5")
    )
    assertEquals(
      said(body, Undecodable.Failure.Unparsable(Undecodable.Reported("unexpected end of input"))),
      WireProblem.Text("the json data at body cannot be read — unexpected end of input")
    )

  private def product(fields: (String, Schema[?])*): Schema[Unit] =
    Schema(
      SchemaType.SProduct[Unit](
        fields.toList.map((name, schema) =>
          SchemaType.SProductField[Unit, Any](FieldName(name), schema.as[Any], _ => None)
        )
      )
    )

  private def patch: Schema[Unit] = product(
    "metadata" -> product("status" -> Schema.schemaForString, "a/b~c" -> Schema.schemaForString).asOption,
    "tags" -> product("add" -> Schema.schemaForString).asIterable[List].asOption
  )

  private def answered(json: String): Vector[WireProblem] =
    Undeclared
      .in(json, patch)
      .toVector
      .flatMap(_.parted)
      .map(part => UtilAnswers().wire(Undecodable(body, Undecodable.Failure.Stray(part))))

  test("an unknown key is undeclared, pointing at it; one that belongs elsewhere is misplaced, pointing at it"):
    val mixed = answered("""{"status":"current","nope":1}""")
    assertEquals(mixed.map(_.`case`), Vector(WireProblem.Case("Undeclared"), WireProblem.Case("Misplaced")))
    assertEquals(mixed.map(_.at), Vector(Vector(WireProblem.Pointer("/nope")), Vector(WireProblem.Pointer("/status"))))
    assertEquals(
      mixed.map(_.text),
      Vector(
        WireProblem.Text("the json data at body cannot be read — unknown key 'nope' (one of: metadata, tags)"),
        WireProblem.Text(
          "the json data at body cannot be read — unknown key 'status' (one of: metadata, tags); " +
            "'status' belongs under 'metadata' (metadata.status)"
        )
      )
    )
    assertEquals(mixed.map(_.group).distinct, Vector(WireProblem.Group("request")))

  test("a nested stray key's pointer walks its path, with an array element's index, escaped as RFC 6901 asks"):
    assertEquals(
      answered("""{"tags":[{"add":"a"},{"add":"b","x/y~z":1}]}""").map(_.at),
      Vector(Vector(WireProblem.Pointer("/tags/1/x~1y~0z")))
    )
    assertEquals(
      answered("""{"metadata":{"nope":1,"also":2}}""").map(_.at),
      Vector(Vector(WireProblem.Pointer("/metadata/nope"), WireProblem.Pointer("/metadata/also")))
    )

  test("a problem that is no stray key points nowhere"):
    assertEquals(UtilAnswers().wire(Undecodable(limit, Undecodable.Failure.Missing)).at, Vector.empty)
