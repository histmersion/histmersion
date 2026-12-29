package com.histmersion
package server

import api.settings.Field
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import kernel.boundary.text.Show.shown
import plugin.api.Plugin
import util.plugins.PluginSet
import util.runtime.Live
import util.settings.Setting

import munit.FunSuite

final class DeclaredPluginSettingsSuite extends FunSuite:
  private def entry(id: Plugin.Info.Id, status: PluginSet.Status): PluginSet.Entry =
    PluginSet.Entry(Plugin.Info(id, Plugin.Info.Version("1.0.0"), Plugin.Spi.current), status)

  test("every found plugin's declared settings are listed from its own defaults, a turned-off plugin's too"):
    val found = Vector(
      entry(Plugin.Info.Id("oa-unpaywall"), PluginSet.Status.Registered),
      entry(Plugin.Info.Id("media-met"), PluginSet.Status.Disabled),
      entry(Plugin.Info.Id("zq-absent"), PluginSet.Status.Registered)
    )
    val set = PluginSet(found, Vector.empty, Vector.empty, Map.empty, Vector.empty)
    val declared = DeclaredPluginSettings(Live.fixed(set), getClass.getClassLoader).declared
    val keys = declared.map(_.key.shown)
    assert(keys.contains("histmersion.plugins.oa-unpaywall.enabled"), keys.toString)
    assert(keys.contains("histmersion.plugins.oa-unpaywall.contact-email"), keys.toString)
    assert(keys.contains("histmersion.plugins.media-met.enabled"), keys.toString)
    assert(!keys.exists(_.startsWith("histmersion.plugins.zq-absent")), keys.toString)
    assertEquals(
      declared.find(_.key.shown == "histmersion.plugins.oa-unpaywall.enabled").map(_.kind),
      Some(Setting.Kind.Flag)
    )
    assert(declared.forall(_.section.shown == "plugins"), declared.map(_.section.shown).distinct.toString)

  test("the settings answer lists the bundled plugins' declared settings in its plugins section"):
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    val composition = TestComposition(
      LibraryOracleServer.bundled,
      Vector.empty,
      TestComposition.owner,
      plugins = TestComposition.bundledPlugins
    ).composition
    val page = composition.settingsControllers
      .page(Some(Field.Key("histmersion.plugins")))
      .fold(problems => fail(problems.toString), identity)
    val keys = page.sections.flatMap(_.fields).map(_.key.shown)
    assertEquals(page.sections.map(_.id.shown), Vector("plugins"))
    assert(keys.contains("histmersion.plugins.oa-unpaywall.enabled"), keys.toString)
    assert(keys.contains("histmersion.plugins.oa-unpaywall.contact-email"), keys.toString)
    assert(keys.size > 12, keys.size.toString)
