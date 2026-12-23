package com.histmersion
package util.database

import munit.FunSuite

final class TestDatabaseNameSuite extends FunSuite:
  test("the same suite is stable in one worktree and isolated from another"):
    val first = TestDatabase.scopedName(suite = "source_referrals", location = "worktree_a", base = "histmersion_test")
    assertEquals(
      first,
      TestDatabase.scopedName(suite = "source_referrals", location = "worktree_a", base = "histmersion_test")
    )
    assertEquals(
      first,
      TestDatabase.scopedName(suite = "SOURCE_REFERRALS", location = "worktree_a", base = "histmersion_test")
    )
    assertNotEquals(
      first,
      TestDatabase.scopedName(suite = "source_referrals", location = "worktree_b", base = "histmersion_test")
    )

  test("the same suite and location against another base database get another scratch database"):
    assertNotEquals(
      TestDatabase.scopedName(suite = "collections", location = "shared_cache", base = "histmersion_test"),
      TestDatabase.scopedName(suite = "collections", location = "shared_cache", base = "histmersion_second_test")
    )

  test("the base database is the URL's database name"):
    assertEquals(TestDatabase.baseOf("jdbc:postgresql://127.0.0.1:55473/histmersion_test"), "histmersion_test")
    assertEquals(TestDatabase.baseOf("jdbc:postgresql://localhost:55432/queue_two_test"), "queue_two_test")

  test("long and non-ASCII names keep the test suffix within PostgreSQL's identifier limit"):
    val name = TestDatabase.scopedName(suite = "É" * 100, location = "worktree_a", base = "b" * 63)
    assert(name.endsWith("_test"))
    assert(name.length <= 63)
    assert(name.forall(character => character <= 127))

  test("sanitized suite prefixes retain distinct identities"):
    assertNotEquals(
      TestDatabase.scopedName(suite = "source-referrals", location = "worktree_a", base = "histmersion_test"),
      TestDatabase.scopedName(suite = "source_referrals", location = "worktree_a", base = "histmersion_test")
    )
