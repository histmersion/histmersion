package com.histmersion
package kernel.boundary.db

import munit.FunSuite

import java.sql.SQLException

final class ConcurrentUpdateSuite extends FunSuite:
  private def raced(failure: Throwable): Boolean = failure match
    case ConcurrentUpdate() => true
    case _                  => false

  test("another session's write to the same shared catalog row is a concurrent update"):
    assert(raced(SQLException("tuple concurrently updated", "XX000")))
    assert(raced(SQLException("duplicate key value violates unique constraint", "23505")))

  test("a concurrent update is found through the causes a driver or a library wraps it in"):
    val wrapped = RuntimeException("statement failed", SQLException("tuple concurrently updated", "XX000"))
    assert(raced(IllegalStateException("outer", wrapped)))

  test("any other failure is no concurrent update"):
    assert(!raced(SQLException("permission denied to create role", "42501")))
    assert(!raced(SQLException("could not open relation", "XX000")))
    assert(!raced(SQLException("no state")))
    assert(!raced(RuntimeException("connection refused")))
