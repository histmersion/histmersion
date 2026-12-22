package com.histmersion
package util.database

import domain.kernel.database.SharedScope

import munit.FunSuite

final class AmbientSuite extends FunSuite:
  test("a binding is seen only inside its work and is gone after it"):
    val ambient = Ambient[String]()
    assertEquals(ambient.bound, None)
    assertEquals(ambient.binding("outer")(ambient.bound), Some("outer"))
    assertEquals(ambient.bound, None)

  test("an inner binding restores the outer one when its work ends"):
    val ambient = Ambient[String]()
    val seen = ambient.binding("outer") {
      val inner = ambient.binding("inner")(ambient.bound)
      (inner, ambient.bound)
    }
    assertEquals(seen, (Some("inner"), Some("outer")))
    assertEquals(ambient.bound, None)

  test("a binding ends when its work throws"):
    val ambient = Ambient[String]()
    val _ = intercept[IllegalArgumentException] {
      ambient.binding("failing")(throw IllegalArgumentException("scope exit"))
    }
    assertEquals(ambient.bound, None)

  test("a binding marks its thread as inside a shared scope until its work ends"):
    val ambient = Ambient[String]()
    assertEquals(ambient.binding("outer")(SharedScope.isEntered), true)
    assertEquals(SharedScope.isEntered, false)

  test("two ambients keep their own bindings"):
    val first = Ambient[String]()
    val second = Ambient[String]()
    assertEquals(first.binding("one")((first.bound, second.bound)), (Some("one"), None))
