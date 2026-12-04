package com.histmersion.kernel

import munit.FunSuite

final class SecretSuite extends FunSuite:
  test("a secret prints nothing of its value"):
    assertEquals(Secret("hunter2").toString, "Secret(hidden)")
    assert(!Secret("hunter2").map(_.reverse).toString.contains("2retnuh"))

  test("a secret is transformed by pure functions and revealed with the boundary's Use"):
    given Secret.Use = Secret.Use()
    assertEquals(Secret("token").map(_.length).reveal, 5)
    assertEquals(Secret("a").flatMap(value => Secret(value + "b")).reveal, "ab")

  test("a secret is not revealed without a Use"):
    assert(compileErrors("""Secret("token").reveal""").contains("Use"))

  test("a secret verifies an offered value by the given check, without revealing itself"):
    assert(Secret("sesame").verifies("sesame")(_ == _))
    assert(!Secret("sesame").verifies("open")(_ == _))

  test("secrets do not compare"):
    assert(compileErrors("""Secret("a") == Secret("a")""").contains("cannot be compared"))
