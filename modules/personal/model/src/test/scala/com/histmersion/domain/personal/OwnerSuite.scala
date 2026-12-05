package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.principal.{Principal, User}
import com.histmersion.domain.kernel.problem.Outcome
import com.histmersion.util.nonempty.NonEmptyVector
import java.time.Instant
import munit.FunSuite

final class OwnerSuite extends FunSuite:
  private val user = Id.v7[User](Instant.parse("2026-12-05T00:00:00Z"), Id.Random(high = 5L, low = 6L))

  test("the local person and a signed-in person own what they mark"):
    assertEquals(Personal.Owner.of(Principal.Local), Right(Personal.Owner.Local))
    assertEquals(Personal.Owner.of(Principal.Person(user)), Right(Personal.Owner.Person(user)))

  test("an anonymous request owns nothing and is refused"):
    assertEquals(Personal.Owner.of(Principal.Anonymous), Left(NonEmptyVector.one(Personal.Problem.Anonymous)))
    assertEquals(Personal.Problem.Anonymous.outcome, Outcome.Refused)
