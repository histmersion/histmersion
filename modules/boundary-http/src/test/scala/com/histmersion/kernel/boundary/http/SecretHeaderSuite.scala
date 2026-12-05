package com.histmersion.kernel.boundary.http

import com.histmersion.kernel.Secret
import munit.FunSuite

final class SecretHeaderSuite extends FunSuite:
  test("a secret becomes the outgoing header's value, and only there"):
    val secret = Secret(Fields.Token("Bearer zq-token"))
    val header = SecretHeader.revealed(Fields.Name("Authorization"), secret)
    assertEquals(header.name, "Authorization")
    assertEquals(header.value, "Bearer zq-token")
    assert(!secret.toString.contains("zq-token"))
