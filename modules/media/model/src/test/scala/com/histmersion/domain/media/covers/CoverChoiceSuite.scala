package com.histmersion
package domain.media.covers

import munit.FunSuite

final class CoverChoiceSuite extends FunSuite:
  test("linked Calibre candidates require master's exact ASCII numeric identifier"):
    Vector(CoverCandidates.Calibre("0"), CoverCandidates.Calibre("42"), CoverCandidates.Calibre("00042")).foreach { id =>
      assertEquals(CoverCandidates.Calibre.numeric(id), Some(id))
    }
    Vector(
      CoverCandidates.Calibre(""),
      CoverCandidates.Calibre(" 42 "),
      CoverCandidates.Calibre("-1"),
      CoverCandidates.Calibre("12x"),
      CoverCandidates.Calibre("١٢")
    ).foreach { id =>
      assertEquals(CoverCandidates.Calibre.numeric(id), None)
    }

  test("an available nonblank Calibre cover precedes external identifiers"):
    assertEquals(
      CoverChoice.choose(
        Some(CoverChoice.Local(" cover.jpg ")),
        Vector(CoverChoice.Isbn("9780306406157")),
        Some(CoverChoice.Oclc("123"))
      ),
      Some(CoverChoice.Pick.Calibre(CoverChoice.Local("cover.jpg")))
    )

  test("the first usable ISBN precedes OCLC and blank local covers"):
    assertEquals(
      CoverChoice.choose(
        Some(CoverChoice.Local(" ")),
        Vector(CoverChoice.Isbn("broken"), CoverChoice.Isbn("0-306-40615-2"), CoverChoice.Isbn("9780306406157")),
        Some(CoverChoice.Oclc("123"))
      ),
      Some(CoverChoice.Pick.OpenLibrary(CoverChoice.Key.Isbn(CoverChoice.Isbn("0306406152"))))
    )

  test("ISBN normalisation preserves master's length policy without adding checksum refusal"):
    Vector(
      CoverChoice.Isbn(" 0-8044-2957-x ") -> CoverChoice.Isbn("080442957X"),
      CoverChoice.Isbn("ISBN 978-0-306-40615-7") -> CoverChoice.Isbn("9780306406157"),
      CoverChoice.Isbn("0000000000") -> CoverChoice.Isbn("0000000000")
    )
      .foreach { (input, expected) =>
        assertEquals(CoverChoice.Isbn.normalised(input), Some(expected))
      }
    Vector(
      CoverChoice.Isbn(""),
      CoverChoice.Isbn("123"),
      CoverChoice.Isbn("X80442957X"),
      CoverChoice.Isbn("978030640615X")
    ).foreach { input =>
      assertEquals(CoverChoice.Isbn.normalised(input), None)
    }

  test("OCLC drops the prefix and leading zeros and keeps the first number"):
    Vector(
      CoverChoice.Oclc(" (OCoLC)00012345 trailing 9") -> CoverChoice.Oclc("12345"),
      CoverChoice.Oclc("ocm00000123") -> CoverChoice.Oclc("123"),
      CoverChoice.Oclc("42") -> CoverChoice.Oclc("42")
    ).foreach { (input, expected) =>
      assertEquals(CoverChoice.Oclc.normalised(input), Some(expected))
    }
    Vector(CoverChoice.Oclc(""), CoverChoice.Oclc("OCLC"), CoverChoice.Oclc("00000")).foreach { input =>
      assertEquals(CoverChoice.Oclc.normalised(input), None)
    }
    assertEquals(
      CoverChoice.choose(None, Vector(CoverChoice.Isbn("invalid")), Some(CoverChoice.Oclc("ocm00000123"))),
      Some(CoverChoice.Pick.OpenLibrary(CoverChoice.Key.Oclc(CoverChoice.Oclc("123"))))
    )
    assertEquals(CoverChoice.choose(None, Vector.empty, None), None)
