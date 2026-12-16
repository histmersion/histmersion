package com.histmersion
package domain.kernel.entity

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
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

  test("UUID prefixes match the canonical PostgreSQL text and reject wildcard or non-hex inputs"):
    val id = Id.of[IdOrderSuite](UUID(0x1234567812345678L, 0x8000000000000001L))
    assert(Id.hasPrefix(id, Id.Prefix("12345678-1234")))
    assert(Id.hasPrefix(id, Id.Prefix("12345678-1234-5678-8000-000000000001")))
    assert(!Id.hasPrefix(id, Id.Prefix("12345678-5678")))
    Vector(Text(""), Text("%"), Text("_"), Text("g"), Text("ABC"), Text(" ")).foreach { text =>
      assert(Id.Prefix.lift.parsed(text).isLeft)
    }
    assertEquals(Id.Prefix.lift.parsed(Text("abc-123")), Right(Id.Prefix("abc-123")))

  private object Text extends Newtype[String, Pure]
