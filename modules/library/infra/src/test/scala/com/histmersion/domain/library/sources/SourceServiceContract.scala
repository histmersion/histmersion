package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.problem.Problem
import com.histmersion.domain.library.{Citekey, LibraryState}
import munit.FunSuite

abstract class SourceServiceContract extends FunSuite:
  protected def withService[A](seeded: LibraryState)(use: SourceService => A): A

  private val library = LibraryState(
    sources = Map(Samples.tell.citekey -> Samples.tell, Samples.bare.citekey -> Samples.bare),
    renamed = Map(Citekey("zqalpha1989_walls") -> Samples.tell.citekey),
    bodies = Map(Samples.tell.citekey -> Samples.tellBody)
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
