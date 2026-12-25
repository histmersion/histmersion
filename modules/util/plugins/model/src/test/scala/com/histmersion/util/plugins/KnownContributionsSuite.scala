package com.histmersion
package util.plugins

import domain.kernel.contribution.PluginContribution
import plugin.api.{Plugin, Registry, SourceFetcher}

import munit.FunSuite

final class KnownContributionsSuite extends FunSuite:
  private object Unanswering extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open
    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      SourceFetcher.Fetched.Elsewhere(Vector.empty)

  private val loaded = PluginSet(
    plugins = Vector.empty,
    vaults = Vector.empty,
    fetchers = Vector(Staged.Contribution[SourceFetcher](Plugin.Info.Id("oabooks"), Registry.Id("oapen"), Unanswering)),
    credentials = Map.empty,
    notes = Vector.empty
  )
  private val directory = loaded.directory(KnownContributions.firstParty)

  private def fetcher(id: String): PluginContribution =
    PluginContribution(PluginContribution.Kind.Fetcher, PluginContribution.Id.lift.rewrapped(Registry.Id.of(id)))

  test("a loaded contribution stands installed by the plugin that registered it"):
    assertEquals(
      directory.standing(fetcher("oapen")),
      PluginContribution.Standing.Installed(PluginContribution.Plugin("oabooks"))
    )

  test("a first-party contribution that is not loaded stands known, with its plugin"):
    assertEquals(
      directory.standing(fetcher("unpaywall")),
      PluginContribution.Standing.Known(PluginContribution.Plugin("oa-unpaywall"))
    )
    assertEquals(
      directory.standing(fetcher("pmc-text")),
      PluginContribution.Standing.Known(PluginContribution.Plugin("pmc"))
    )

  test("an id no plugin registers and no first-party plugin owns stands not installed, never refused"):
    assertEquals(directory.standing(fetcher("zq-gone")), PluginContribution.Standing.NotInstalled)
    assertEquals(directory.standing(fetcher("doab")), PluginContribution.Standing.NotInstalled)

  test("the same id stands per kind: a media collection's wikidata is not the catalogue's"):
    val media = PluginContribution(PluginContribution.Kind.Media, PluginContribution.Id("wikidata"))
    val catalogue = PluginContribution(PluginContribution.Kind.Catalogue, PluginContribution.Id("wikidata"))
    assertEquals(
      directory.standing(media),
      PluginContribution.Standing.Known(PluginContribution.Plugin("media-wikidata"))
    )
    assertEquals(
      directory.standing(catalogue),
      PluginContribution.Standing.Known(PluginContribution.Plugin("events-wikidata"))
    )
