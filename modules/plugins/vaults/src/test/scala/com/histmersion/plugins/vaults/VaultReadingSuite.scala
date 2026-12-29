package com.histmersion
package plugins.vaults

import plugin.api.{Plugin, SecretVault}

import munit.FunSuite

final class VaultReadingSuite extends FunSuite:
  private val password = VaultReference.Field("password")

  private def asked(item: String): VaultReference = askedFor(item, password)

  private def askedFor(item: String, field: VaultReference.Field): VaultReference =
    VaultReference(VaultReference.Item.of(item), field)

  test("a reference names its item and, after the last '#', its field; without one the default field"):
    assertEquals(
      VaultReference.parsed(SecretVault.Reference("Work/Anna's Archive#password"), password),
      Right(asked("Work/Anna's Archive"))
    )
    assertEquals(
      VaultReference.parsed(SecretVault.Reference("a#b#UserName"), password),
      Right(askedFor("a#b", VaultReference.Field("UserName")))
    )
    assertEquals(
      VaultReference.parsed(SecretVault.Reference(" Portal #"), password),
      Right(asked("Portal"))
    )

  test("a reference that could be an option or holds a control character is invalid"):
    val invalid = Left(Plugin.Failure.Invalid(Plugin.Failure.Field("reference")))
    assertEquals(VaultReference.parsed(SecretVault.Reference("--help"), password), invalid)
    assertEquals(VaultReference.parsed(SecretVault.Reference("a\nb"), password), invalid)
    assertEquals(VaultReference.parsed(SecretVault.Reference("#password"), password), invalid)

  test("a YubiKey setting is a slot 1 or 2 with an optional serial; detection keeps the connected ones in order"):
    assertEquals(KeePassXc.Slot.parsed("1:22433233"), Right(KeePassXc.Slot(1, Some(22433233L))))
    assertEquals(KeePassXc.Slot.parsed("2"), Right(KeePassXc.Slot(2, None)))
    assert(KeePassXc.Slot.parsed("3:1").isLeft)
    assert(KeePassXc.Slot.parsed("1:x").isLeft)
    val slots = Vector(KeePassXc.Slot(1, Some(1L)), KeePassXc.Slot(1, Some(2L)), KeePassXc.Slot(2, None))
    assertEquals(KeePassXc.planned(slots, Some(Set(2L))), Vector(KeePassXc.Slot(1, Some(2L)), KeePassXc.Slot(2, None)))
    assertEquals(KeePassXc.planned(slots, None), slots)
    assertEquals(KeePassXc.serials(Vector("22433233", " 22462815 ", "WARNING x")), Set(22433233L, 22462815L))

  test("a session's answers are the segments between its prompts, an echoed command dropped"):
    val references = Vector(asked("A B"), asked("C"), askedFor("D", VaultReference.Field("UserName")))
    assertEquals(
      KeePassXc.answers(Vector("kp2db> one", "kp2db> kp2db> show -q -a UserName D", "three", "kp2db> "), references),
      Some(Vector(Some("one"), None, Some("three")))
    )
    assertEquals(
      KeePassXc.answers(Vector("kp2db> one", "kp2db> two", "kp2db> kp2db> "), references),
      Some(Vector(Some("one"), Some("two"), None))
    )
    assertEquals(KeePassXc.answers(Vector("no prompt"), references), None)
    assertEquals(KeePassXc.shown(asked("Work/Anna's Archive")), "show -q -a password Work/Anna's\\ Archive")

  test("KeePassXC's messages are read into what to do next"):
    assertEquals(KeePassXc.Said.of("error: invalid credentials were provided"), KeePassXc.Said.Locked)
    assertEquals(KeePassXc.Said.of("could not find entry with path x."), KeePassXc.Said.NoEntry)
    assertEquals(KeePassXc.Said.of("could not find hardware key."), KeePassXc.Said.KeyAbsent)
    assertEquals(KeePassXc.Said.of("challenge-response failed"), KeePassXc.Said.Challenge)
    assertEquals(KeePassXc.Said.of("timed out waiting for user interaction"), KeePassXc.Said.NotTouched)
    assertEquals(KeePassXc.Said.of("something else"), KeePassXc.Said.Other)
    assertEquals(OnePassword.refusal("\"x\" isn't an item."), Plugin.Failure.NotFound)
    assertEquals(Bitwarden.refusal("not found."), Plugin.Failure.NotFound)
