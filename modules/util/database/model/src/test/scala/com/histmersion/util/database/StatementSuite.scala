package com.histmersion.util.database

import com.histmersion.domain.kernel.problem.Problem
import munit.FunSuite

final class StatementSuite extends FunSuite:
  private def judged(text: String): Either[Vector[Problem], String] =
    Statement.single(Statement.Asked.of(text)).left.map(_.toVector).map(Statement.text)

  test("one statement passes as written, with or without a trailing semicolon and comments"):
    assertEquals(judged("SELECT 1"), Right("SELECT 1"))
    assertEquals(judged("SELECT 1;"), Right("SELECT 1;"))
    assertEquals(
      judged("  -- the count\nSELECT count(*) FROM sources; -- done"),
      Right("  -- the count\nSELECT count(*) FROM sources; -- done")
    )
    assertEquals(judged("/* a /* nested */ note */ SELECT 2").isRight, true)

  test("a semicolon inside a string, an identifier, a dollar quote or a comment ends nothing"):
    assert(judged("SELECT 'a;b', \"c;d\" FROM t").isRight)
    assert(judged("SELECT 'it''s; fine'").isRight)
    assert(judged("SELECT $$x;y$$, $tag$ ; $tag$").isRight)
    assert(judged("SELECT 1 /* ; */ -- ;\n").isRight)
    assert(judged("SELECT $1, $2 FROM t").isRight)

  test("two statements are refused, however they are hidden"):
    assertEquals(judged("SET TRANSACTION READ WRITE; DELETE FROM sources"), Left(Vector(Statement.Problem.Several(2))))
    assertEquals(judged("SELECT 1; SELECT 2; SELECT 3"), Left(Vector(Statement.Problem.Several(3))))
    assertEquals(judged("SELECT 'a'';'; DELETE FROM t"), Left(Vector(Statement.Problem.Several(2))))

  test("nothing to run is refused"):
    assertEquals(judged(""), Left(Vector(Statement.Problem.Empty)))
    assertEquals(judged(" ; ; -- nothing\n"), Left(Vector(Statement.Problem.Empty)))

  test("a transaction or session control is refused by its first word, in any case"):
    assertEquals(judged("set statement_timeout = 0"), Left(Vector(Statement.Problem.Controls(Statement.Word("SET")))))
    assertEquals(judged("/* hi */ Begin"), Left(Vector(Statement.Problem.Controls(Statement.Word("BEGIN")))))
    assertEquals(judged("DO $$ BEGIN END $$"), Left(Vector(Statement.Problem.Controls(Statement.Word("DO")))))
    assert(judged("WITH settings AS (SELECT 1) SELECT * FROM settings").isRight)
