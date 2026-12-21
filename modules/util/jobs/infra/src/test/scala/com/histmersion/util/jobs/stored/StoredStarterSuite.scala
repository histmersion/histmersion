package com.histmersion
package util.jobs.stored

import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, User}

import munit.FunSuite

import java.util.UUID

final class StoredStarterSuite extends FunSuite:
  test("the stored starter round trips every principal without involving attribution"):
    val person = Principal.Person(Id.of[User](UUID.fromString("00000000-0000-7000-8000-000000000001")))
    Vector(Principal.Local, Principal.Anonymous, person).foreach { principal =>
      assertEquals(StoredStarter.Document.read(StoredStarter.Document.of(principal)), Some(principal))
    }

  test("a missing or incompatible stored identity is refused without a principal fallback"):
    Vector(
      StoredStarter.Document("{}"),
      StoredStarter.Document("{\"principal\":null}"),
      StoredStarter.Document("{\"principal\":{\"type\":\"Unknown\"}}"),
      StoredStarter.Document("not JSON")
    ).foreach(document => assertEquals(StoredStarter.Document.read(document), None))
