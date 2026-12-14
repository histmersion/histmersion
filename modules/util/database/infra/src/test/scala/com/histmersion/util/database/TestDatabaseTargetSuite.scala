package com.histmersion
package util.database

import munit.FunSuite

final class TestDatabaseTargetSuite extends FunSuite:
  test("local test targets accept the configured port, including CI's throwaway cluster"):
    Vector(
      "jdbc:postgresql://127.0.0.1:55432/m8_test",
      "jdbc:postgresql://127.0.0.1:55473/m8_test",
      "jdbc:postgresql://localhost:49152/m8_test",
      "jdbc:postgresql://[::1]:49153/m8_test"
    ).foreach(TestDatabase.checkedTarget)

  test("remote hosts and non-test databases are refused before opening a connection"):
    Vector(
      "jdbc:postgresql://example.org:55432/m8_test",
      "jdbc:postgresql://127.0.0.1.example.org:55432/m8_test",
      "jdbc:postgresql://localhost.example.org:55432/m8_test",
      "jdbc:postgresql://127.0.0.1:55473/live",
      "jdbc:postgresql://127.0.0.1:55473/live/other_test",
      "jdbc:postgresql://127.0.0.1:55473/other_test?options=unsafe",
      "jdbc:postgresql://127.0.0.1:55473/other_test#fragment",
      "jdbc:postgresql://user@127.0.0.1:55473/other_test",
      "jdbc:mysql://127.0.0.1:55473/other_test",
      "jdbc:postgresql:other_test"
    ).foreach(url => intercept[IllegalArgumentException](TestDatabase.checkedTarget(url)))
