package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.problem.Problem
import com.histmersion.domain.library.{Citekey, LibraryState}
import munit.FunSuite

abstract class SourceServiceContract extends FunSuite:
  protected def withService[A](seeded: LibraryState)(use: SourceService => A): A

  private val library = LibraryState(
    sources = Map(Samples.tell.citekey -> Samples.tell, Samples.bare.citekey -> Samples.bare),
    renamed = Map(Citekey("zqalpha1989_walls") -> Samples.tell.citekey),
    bodies = Map(Samples.tell.citekey -> Samples.tellBody),
    edges = Vector.empty,
    unresolved = Vector.empty,
    findings = Vector.empty
  )

  test("a source's body is its chunks in order, under its current citekey too"):
    withService(library) { sources =>
      assertEquals(sources.body(Samples.tell.citekey), Right(Samples.tellBody))
      assertEquals(sources.body(Citekey("zqalpha1989_walls")), Right(Samples.tellBody))
    }

  test("a source without chunks has an empty body; a citekey no source has is missing"):
    withService(library) { sources =>
      assertEquals(sources.body(Samples.bare.citekey), Right(Body.empty))
      assertEquals(
        sources.body(Citekey("zqnobody1900_y")).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  private def literally(text: Passages.Query): Passages.Asked =
    Passages.Asked(query = text, form = Passages.Form.Literal, shown = None, context = None)

  test("passages are found in the body under the current citekey, at the offsets its text has"):
    withService(library) { sources =>
      val found = sources.passages(Citekey("zqalpha1989_walls"), literally(Passages.Query("FELL")))
      assertEquals(found.map(_.citekey), Right(Samples.tell.citekey))
      assertEquals(
        found.map(_.shown.map(passage => (passage.from, passage.heading, passage.spans))),
        Right(
          Vector(
            (
              Body.Offset(0),
              Some(Body.Heading("Zqtell > The walls")),
              Vector(Passages.Span(Body.Offset(49), Body.Offset(53)))
            )
          )
        )
      )
    }

  test("a source without a body has no passages; a blank query and a missing source are refused"):
    withService(library) { sources =>
      assertEquals(
        sources
          .passages(Samples.bare.citekey, literally(Passages.Query("x")))
          .map(found => (found.matches, found.searched)),
        Right((Passages.Count(0), Body.Length(0)))
      )
      assertEquals(
        sources.passages(Samples.tell.citekey, literally(Passages.Query(" "))).left.map(_.toVector),
        Left(Vector[Problem](Passages.Problem.Unasked))
      )
      assertEquals(
        sources.passages(Citekey("zqnobody1900_y"), literally(Passages.Query("x"))).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }

  test("the citekeys are every source's, in byte order; the aliases every former citekey with its current one"):
    withService(library) { sources =>
      assertEquals(sources.citekeys, Right(Vector(Samples.tell.citekey, Samples.bare.citekey)))
      assertEquals(
        sources.aliases,
        Right(Vector(Source.Alias(former = Citekey("zqalpha1989_walls"), current = Samples.tell.citekey)))
      )
    }

  test("a source is read whole by its citekey, every field as it was stored"):
    withService(library) { sources =>
      assertEquals(sources.get(Samples.tell.citekey), Right(Samples.tell))
      assertEquals(sources.get(Samples.bare.citekey), Right(Samples.bare))
    }

  test("a former citekey reads the source under its current one"):
    withService(library) { sources =>
      assertEquals(sources.get(Citekey("zqalpha1989_walls")).map(_.citekey), Right(Samples.tell.citekey))
    }

  test("a citekey no source has, now or before, is missing"):
    withService(library) { sources =>
      assertEquals(
        sources.get(Citekey("zqnobody1900_y")).left.map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(Citekey("zqnobody1900_y"))))
      )
    }
