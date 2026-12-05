package com.histmersion.domain.personal.stored

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.principal.User
import com.histmersion.domain.personal.Personal
import com.histmersion.util.database.Schema
import java.time.Instant
import munit.FunSuite

final class StoredOwnerSuite extends FunSuite:
  private val user = Id.v7[User](Instant.parse("2026-12-05T00:00:00Z"), Id.Random(high = 5L, low = 6L))

  test("'local' is the local person, a user id a signed-in person"):
    assertEquals(StoredOwner("local", None).owner, Right(Personal.Owner.Local))
    assertEquals(StoredOwner("anything", Some(user)).owner, Right(Personal.Owner.Person(user)))

  test("any other text is a malformed row, read as unreadable rather than as someone"):
    assertEquals(StoredOwner("guest", None).owner, Left(Malformed.UnknownOwner))
    assertEquals(Malformed.UnknownOwner.column, Schema.Column("user_id"))
