package com.histmersion
package util.settings

import munit.FunSuite

final class CatalogueSuite extends FunSuite:
  test("a key inside an open block is a setting of its own: any kind, its section, its credential rule"):
    val found = Catalogue.opened(Setting.Key("histmersion.plugins.demo.api-key"))
    assertEquals(
      found.map(setting => (setting.kind, setting.section, setting.credential, setting.change)),
      Some((Setting.Kind.Any, Setting.Section("plugins"), Some(Setting.Credential.Reference), Setting.Change.Rebuilt))
    )

  test("a secret's name makes a credential only of a setting that holds text"):
    val named = Setting.Key("histmersion.agents.providers.codex.use-api-key")
    assertEquals(Catalogue.credential(named, Setting.Kind.Flag), None)
    assertEquals(Catalogue.credential(named, Setting.Kind.Number), None)
    assertEquals(Catalogue.credential(named, Setting.Kind.Items), None)
    assertEquals(Catalogue.credential(named, Setting.Kind.Text), Some(Setting.Credential.FromEnvironment))
    assertEquals(
      Catalogue.credential(Setting.Key("histmersion.plugins.demo.token"), Setting.Kind.Any),
      Some(Setting.Credential.Reference)
    )
    assertEquals(Catalogue.credential(Setting.Key("histmersion.ui.title"), Setting.Kind.Text), None)

  test("a plugin's enabled switch is a flag"):
    assertEquals(
      Catalogue.opened(Setting.Key("histmersion.plugins.demo.enabled")).map(_.kind),
      Some(Setting.Kind.Flag)
    )

  test("the open block itself, and a key outside every open block, are no settings"):
    assertEquals(Catalogue.opened(Setting.Key("histmersion.plugins")), None)
    assertEquals(Catalogue.opened(Setting.Key("histmersion.pluginsx.demo")), None)
    assertEquals(Catalogue.opened(Setting.Key("histmersion.ui.title")), None)

  test("the catalogue's own settings come first; an open key is found beside them"):
    val catalogue = Catalogue(Vector.empty, Map.empty)
    assertEquals(
      catalogue.setting(Setting.Key("histmersion.media.collections.per-collection.met.limit")).map(_.section),
      Some(Setting.Section("media"))
    )
    assertEquals(catalogue.setting(Setting.Key("histmersion.ui.title")), None)
