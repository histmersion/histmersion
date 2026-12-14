package com.histmersion
package domain.library.sources

import munit.FunSuite

final class IdentifierSuite extends FunSuite:
  test("ISBN matching converts a valid ISBN-10 and rejects invalid checksums"):
    assertEquals(Source.Isbn.isbn13(Source.Isbn("0-306-40615-2")), Some(Source.Isbn("9780306406157")))
    assertEquals(Source.Isbn.isbn13(Source.Isbn("9780306406158")), None)
    assertEquals(Source.Isbn.isbn13(Source.Isbn("")), None)

  test("DOI matching removes resolver prefixes and preserves absence"):
    assertEquals(Source.Doi(" HTTPS://DX.DOI.ORG/10.1000/WALLS ").normalized, Some(Source.Doi("10.1000/walls")))
    assertEquals(Source.Doi("doi: 10.1000/WALLS").normalized, Some(Source.Doi("10.1000/walls")))
    assertEquals(Source.Doi("   ").normalized, None)

  test("ISBN metadata follows PostgreSQL codepoint order for legacy nonnumeric values"):
    assertEquals(
      Vector(Source.Isbn("𐎀"), Source.Isbn("\ue000")).sorted(using Source.Isbn.codepoint),
      Vector(Source.Isbn("\ue000"), Source.Isbn("𐎀"))
    )
