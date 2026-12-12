package com.histmersion
package domain.library.query

import domain.kernel.problem.{Outcome, Problems}
import util.database.{Schema, Statement}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class QueryServiceSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC)

  private val result = Statement.Result(
    columns = Vector(Statement.Column("citekey")),
    rows = Vector(Vector(Some(Statement.Cell("zqalpha1990_tell"))), Vector(None)),
    completeness = Statement.Completeness.Truncated
  )

  private val sources = Schema.Relation(
    name = Schema.Table("sources"),
    kind = Schema.Kind.Table,
    fields = Vector(Schema.Field(Schema.Column("citekey"), Schema.DataType("text"), Schema.Nullability.Required))
  )

  final private class Answering(answer: Statement.Result) extends Statement.Reader:
    def run(statement: Statement): Either[Problems, Statement.Result] = Right(answer)
    def relations(): Either[Problems, Vector[Schema.Relation]] = Right(Vector(sources))

  private def services: Vector[QueryService] = Vector(
    QueryService(Answering(result), clock),
    QueryService.InMemory(Vector(sources), Map(Statement("SELECT citekey FROM sources") -> result), clock)
  )

  test("one statement is run and answered with its rows, how many, and how long it took"):
    services.foreach { query =>
      assertEquals(
        query.run(Statement.Asked("SELECT citekey FROM sources")),
        Right(
          QueryService.Answered(result = result, count = QueryService.Count(2), elapsed = QueryService.Millis(0L))
        )
      )
    }

  test("the in-memory twin answers a statement it has no recorded answer for as unrecorded"):
    val query = QueryService.InMemory(Vector(sources), Map.empty, clock)
    assertEquals(
      query.run(Statement.Asked("SELECT citekey FROM sources")).left.map(_.toVector),
      Left(Vector(Statement.Problem.Unrecorded))
    )
    assertEquals(Statement.Problem.Unrecorded.outcome, Outcome.Usage)

  test("a batch or a control is refused before anything runs; the schema lists the relations"):
    services.foreach { query =>
      assertEquals(
        query.run(Statement.Asked("SELECT 1; SELECT 2")).left.map(_.toVector),
        Left(Vector(Statement.Problem.Several(2)))
      )
      assertEquals(
        query.run(Statement.Asked("SET search_path = x")).left.map(_.toVector),
        Left(Vector(Statement.Problem.Controls(Statement.Word("SET"))))
      )
      assertEquals(query.relations, Right(Vector(sources)))
    }
