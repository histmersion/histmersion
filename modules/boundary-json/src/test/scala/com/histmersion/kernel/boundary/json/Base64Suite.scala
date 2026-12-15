package com.histmersion
package kernel.boundary.json

import munit.FunSuite

final class Base64Suite extends FunSuite:
  test("encoding round trips empty bytes and signed binary octets"):
    Vector(Vector.empty[Byte], Vector[Byte](0, 1, -1, -128, 127)).foreach { bytes =>
      assertEquals(Base64.decoded(Base64.encoded(bytes)).map(_.toVector), Right(bytes))
    }

  test("the basic decoder accepts padding, unpadded input and outer whitespace"):
    Vector(Base64("AQIDBA=="), Base64("AQIDBA"), Base64(" \nAQIDBA==\t")).foreach { input =>
      assertEquals(Base64.decoded(input).map(_.toVector), Right(Vector[Byte](1, 2, 3, 4)))
    }

  test("empty base64 decodes to an immutable empty value"):
    assertEquals(Base64.decoded(Base64(" ")).map(_.toVector), Right(Vector.empty[Byte]))

  test("invalid input retains the decoder's refusal and does not use MIME whitespace rules"):
    assertEquals(Base64.decoded(Base64("%%%")), Left(Base64.Failure("Illegal base64 character 25")))
    assert(Base64.decoded(Base64("AQ ID")).isLeft)
