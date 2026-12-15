package com.histmersion
package domain.media.assets

import munit.FunSuite

final class BytesSuite extends FunSuite:
  test("SHA-256 preserves the empty, signed-binary and large known vectors"):
    val cases = Vector(
      Vector.empty[Byte] -> "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
      Vector.tabulate(256)(_.toByte) -> "40aff2e9d2d8922e47afd4648e6967497158785fbd1da870e7110266bf944880",
      Vector.fill(1048576)(42.toByte) -> "a3f1b4f1e7ccf5ebb174809fdb35de6026d1ab93b1e33ba2b08e2e85a913bee1"
    )
    cases.foreach { (bytes, expected) =>
      assertEquals(Bytes.Digest.text(Bytes.sha256(Bytes.from(bytes))), expected)
    }
