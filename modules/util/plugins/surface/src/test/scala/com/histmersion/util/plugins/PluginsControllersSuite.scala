package com.histmersion
package util.plugins

import api.plugins.PluginsReport
import plugin.api.{Plugin, Registry, SourceFetcher}

import munit.FunSuite

final class PluginsControllersSuite extends FunSuite:
  private object Unanswering extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open
    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      SourceFetcher.Fetched.Elsewhere(Vector.empty)

  test(
    "every id named in the order, a settings block, the acquisition chain or a model chain but not installed is listed once"
  ):
    val set = PluginSet(
      plugins = Vector.empty,
      vaults = Vector.empty,
      fetchers =
        Vector(Staged.Contribution[SourceFetcher](Plugin.Info.Id("oa-core"), Registry.Id("core"), Unanswering)),
      credentials = Map.empty,
      notes = Vector(
        PluginSet.Problem.NotInstalled(Plugin.Info.Id("oa-index")),
        PluginSet.Problem.UnclaimedSettings(Plugin.Info.Id("oa-index")),
        PluginSet.Problem.UnclaimedSettings(Plugin.Info.Id("zq-old"))
      )
    )
    assertEquals(
      PluginsControllers.notInstalled(
        set,
        fetchChain = Vector(Registry.Id("core"), Registry.Id("doab")),
        modelProviders = Vector(Registry.Id("zq-gone"))
      ),
      Vector(
        PluginsReport.Named(PluginsReport.Id("doab"), Vector(PluginsReport.Where.FetchChain)),
        PluginsReport.Named(
          PluginsReport.Id("oa-index"),
          Vector(PluginsReport.Where.Order, PluginsReport.Where.Settings)
        ),
        PluginsReport.Named(PluginsReport.Id("zq-gone"), Vector(PluginsReport.Where.ModelChain)),
        PluginsReport.Named(PluginsReport.Id("zq-old"), Vector(PluginsReport.Where.Settings))
      )
    )
    assertEquals(
      PluginsControllers.notInstalled(PluginSet.empty, fetchChain = Vector.empty, modelProviders = Vector.empty),
      Vector.empty
    )
