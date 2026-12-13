package com.histmersion
package kernel.boundary.json

import munit.FunSuite

import java.util.UUID

final class UuidSuite extends FunSuite:
  test("canonical UUID text accepts outer whitespace and uppercase hex"):
    assertEquals(
      Uuid.parsed(Uuid(" 00000000-0000-0000-0000-0000000000AB ")),
      Some(UUID.fromString("00000000-0000-0000-0000-0000000000ab"))
    )

  test("malformed and abbreviated UUID text has no identity"):
    Vector(Uuid("not-a-uid"), Uuid("1-1-1-1-1"), Uuid("")).foreach(value => assertEquals(Uuid.parsed(value), None))
