package com.histmersion.server

import com.histmersion.api.kernel.problem.Problem as WireProblem
import com.histmersion.operations.registry.Undecodable
import com.histmersion.util.database.{DatabaseProblem, Schema}
import munit.FunSuite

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

  test("a stored value the server cannot read is answered as a fault naming its table and column"):
    val answered = ServerAnswers().wire(DatabaseProblem.Unreadable(Schema.Table("sources"), Schema.Column("period")))
    assertEquals(
      answered,
      WireProblem(
        WireProblem.Group("database"),
        WireProblem.Case("Unreadable"),
        WireProblem.Text("a value stored in sources.period cannot be read; the data needs a repair")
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
