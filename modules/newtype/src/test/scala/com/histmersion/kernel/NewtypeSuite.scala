package com.histmersion.kernel

import munit.FunSuite

final class NewtypeSuite extends FunSuite:
  test("a literal builds a newtype, checked against its constraint at compile time"):
    assertEquals(Samples.Citekey.raw(Samples.Citekey("hattusa_1990")), "hattusa_1990")
    assertEquals(Samples.Title.raw(Samples.Title("Hattusa")), "Hattusa")
    assertEquals(Samples.Year.raw(Samples.Year(-1274)), -1274)

  test("a runtime value does not build a constrained newtype"):
    val errors = compileErrors("""val raw = "hattusa_1990"; Samples.Citekey(raw)""")
    assert(errors.contains("a newtype is built from a literal"), errors)

  test("a runtime value does not build a Pure newtype either"):
    val errors = compileErrors("""val raw = "Hattusa"; Samples.Title(raw)""")
    assert(errors.contains("a newtype is built from a literal"), errors)

  test("a literal that breaks the constraint does not compile"):
    val errors = compileErrors("Samples.Year(0)")
    assert(errors.contains("Could not satisfy a constraint"), errors)

  test("a newtype over a type without literals has no literal constructor"):
    val errors = compileErrors("Samples.Moment(java.time.Instant.EPOCH)")
    assert(errors.contains("has no literals"), errors)

  test("there is no raw value outside the kernel"):
    val errors = compileErrors("""Samples.Title("Hattusa").length""")
    assert(errors.contains("length"), errors)

  test("parse refuses a value the constraint refuses, naming the newtype"):
    Samples.Citekey.parse("Hattusa 1990") match
      case Left(refusal) => assertEquals(refusal.newtype.text, "Citekey")
      case Right(_)      => fail("parse accepted a value its constraint refuses")
    assert(Samples.Citekey.parse("hattusa_1990").isRight)

  test("newtypes order as their base values and compare only with themselves"):
    val years = List(Samples.Year(1), Samples.Year(-5), Samples.Year(3))
    assertEquals(years.sorted.map(Samples.Year.raw), List(-5, 1, 3))
    assert(Samples.Year(1) == Samples.Year(1))
    assert(compileErrors("""Samples.Year(1) == Samples.Title("1")""").contains("cannot be compared"))

  test("the companion's name is its type's"):
    assertEquals(Samples.Title.typeName.text, "Title")
