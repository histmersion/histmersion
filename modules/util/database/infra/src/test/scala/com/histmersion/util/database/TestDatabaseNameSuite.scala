package com.histmersion
package util.database

import munit.FunSuite

final class TestDatabaseNameSuite extends FunSuite:
  test("the same suite is stable in one worktree and isolated from another"):
    val first = TestDatabase.scopedName(suite = "source_referrals", location = "worktree_a")
    assertEquals(first, TestDatabase.scopedName(suite = "source_referrals", location = "worktree_a"))
    assertEquals(first, TestDatabase.scopedName(suite = "SOURCE_REFERRALS", location = "worktree_a"))
    assertNotEquals(first, TestDatabase.scopedName(suite = "source_referrals", location = "worktree_b"))

  test("long and non-ASCII names keep the test suffix within PostgreSQL's identifier limit"):
    val name = TestDatabase.scopedName(suite = "É" * 100, location = "worktree_a")
    assert(name.endsWith("_test"))
    assert(name.length <= 63)
    assert(name.forall(character => character <= 127))

  test("sanitized suite prefixes retain distinct identities"):
    assertNotEquals(
      TestDatabase.scopedName(suite = "source-referrals", location = "worktree_a"),
      TestDatabase.scopedName(suite = "source_referrals", location = "worktree_a")
    )
