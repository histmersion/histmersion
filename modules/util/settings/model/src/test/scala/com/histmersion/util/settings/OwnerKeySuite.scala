package com.histmersion
package util.settings

import kernel.Secret

import munit.FunSuite

import java.security.SecureRandom

final class OwnerKeySuite extends FunSuite:
  private def access(key: Option[Access.Written]): Access =
    Access(
      trusted = Vector.empty,
      authenticated = Vector.empty,
      refused = Vector.empty,
      proxies = Vector.empty,
      hosts = Vector.empty,
      origins = Vector.empty,
      key = key.map(Secret(_)),
      delegate = None
    )

  private def origin(owner: OwnerKey): String = owner match
    case OwnerKey.Configured(_) => "configured"
    case OwnerKey.Stored(_)     => "stored"
    case OwnerKey.Drawn(_, _)   => "drawn"

  private def opens(owner: OwnerKey, offered: Access.Written): Boolean =
    owner.secret.verifies(offered)((own, other) => own == other)

  test("a configured key wins over the stored one, and nothing is drawn"):
    val chosen = OwnerKey.chosen(
      access(Some(Access.Written("from-env"))),
      Some(OwnerKey.Text("stored")),
      SecureRandom()
    )
    assertEquals(origin(chosen), "configured")
    assert(opens(chosen, Access.Written("from-env")))

  test("a blank configured key counts as none"):
    assertEquals(access(Some(Access.Written("  "))).ownKey, None)

  test("with no configured key the stored file's first non-blank line is the key"):
    val chosen =
      OwnerKey.chosen(access(None), Some(OwnerKey.Text("\n  kept-key  \nsecond\n")), SecureRandom())
    assertEquals(origin(chosen), "stored")
    assert(opens(chosen, Access.Written("kept-key")))

  test("with neither, a fresh key of 256 bits is drawn, and the line to store holds that key"):
    OwnerKey.chosen(access(Some(Access.Written(""))), Some(OwnerKey.Text("  \n")), SecureRandom()) match
      case drawn @ OwnerKey.Drawn(_, line) =>
        val key = line.firstLine.getOrElse(fail("the stored line holds no key"))
        assert(opens(drawn, key))
        assertEquals(key.line.length, 65)
        assert(key.line.trim.forall(char => "0123456789abcdef".contains(char)), key.line)
      case OwnerKey.Configured(_) | OwnerKey.Stored(_) => fail("expected a drawn key")

  test("two drawn keys differ"):
    val source = SecureRandom()
    val lines = Vector.fill(2)(OwnerKey.chosen(access(None), None, source)).collect { case OwnerKey.Drawn(_, line) =>
      line.firstLine
    }
    assertEquals(lines.distinct.length, 2)
