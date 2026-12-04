package com.histmersion.util.settings

import munit.FunSuite

final class DisclosureSuite extends FunSuite:
  private val reference = Setting.Credential.Reference
  private val environment = Setting.Credential.FromEnvironment

  test("an empty or blank credential is unset"):
    assertEquals(Setting.Text("").disclosed(reference), Setting.Disclosure(Setting.Form.Unset, None))
    assertEquals(Setting.Text("  ").disclosed(environment), Setting.Disclosure(Setting.Form.Unset, None))

  test("a credential read from the environment is plain, whatever it looks like"):
    assertEquals(Setting.Text("env:HOME").disclosed(environment), Setting.Disclosure(Setting.Form.Plain, None))

  test("a reference shows where it points, a literal only its scheme"):
    assertEquals(
      Setting.Text(" env:HISTMERSION_CORE_KEY ").disclosed(reference),
      Setting.Disclosure(Setting.Form.Environment, Some(Setting.Text("env:HISTMERSION_CORE_KEY")))
    )
    assertEquals(
      Setting.Text("keepassxc:Histmersion/CORE#password").disclosed(reference),
      Setting.Disclosure(Setting.Form.Vault, Some(Setting.Text("keepassxc:Histmersion/CORE#password")))
    )
    assertEquals(
      Setting.Text("value:abc123").disclosed(reference),
      Setting.Disclosure(Setting.Form.Literal, Some(Setting.Text("value:***")))
    )

  test("a malformed reference is plain and shows nothing"):
    List(
      Setting.Text("abc123"),
      Setting.Text("value:"),
      Setting.Text("env:1BAD"),
      Setting.Text("Vault:x"),
      Setting.Text(":x"),
      Setting.Text("keepassxc:")
    ).foreach { written =>
      assertEquals(written.disclosed(reference), Setting.Disclosure(Setting.Form.Plain, None), written.toString)
    }
