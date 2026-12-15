package com.histmersion
package domain.kernel.entity

import munit.FunSuite

import java.util.UUID

final class IdOrderSuite extends FunSuite:
  test("UUID order matches PostgreSQL's unsigned bytes across both signed-long boundaries"):
    val values = Vector(
      "00000000-0000-0000-0000-000000000000",
      "00000000-0000-0000-7fff-ffffffffffff",
      "00000000-0000-0000-8000-000000000000",
      "7fffffff-ffff-ffff-ffff-ffffffffffff",
      "80000000-0000-0000-0000-000000000000",
      "ffffffff-ffff-ffff-ffff-ffffffffffff"
    )
      .map(text => Id.of[IdOrderSuite](Option(UUID.fromString(text)).getOrElse(fail("invalid UUID fixture"))))
    assertEquals(values.reverse.sortWith(_.precedes(_)), values)
    values.foreach(id => assert(!id.precedes(id)))
