package com.histmersion.domain.personal

import com.histmersion.domain.kernel.problem.Problem
import munit.FunSuite

final class NoteSuite extends FunSuite:
  private def tidied(written: Note.Written): Either[Vector[Problem], Note.Body] =
    written.tidied(Note.Length(12)).left.map(_.toVector)

  test("CRLF becomes LF and the trailing blanks go; blanks inside stay"):
    assertEquals(tidied(Note.Written("a\r\nb  c \r\n \t")), Right(Note.Body("a\nb  c")))

  test("a lone CR is kept, as master kept it"):
    assertEquals(tidied(Note.Written("a\rb")), Right(Note.Body("a\rb")))

  test("a text of blanks only, or of nothing, is refused as blank"):
    Vector(Note.Written(""), Note.Written(" \r\n\t "), Note.Written("\u0001")).foreach(written =>
      assertEquals(tidied(written), Left(Vector(Note.Problem.Blank)))
    )

  test("the length is counted after tidying, and the longest allowed is admitted"):
    assertEquals(tidied(Note.Written("twelve chars    \r\n")), Right(Note.Body("twelve chars")))
    assertEquals(tidied(Note.Written("thirteen char")), Left(Vector(Note.Problem.TooLong(Note.Length(12)))))
