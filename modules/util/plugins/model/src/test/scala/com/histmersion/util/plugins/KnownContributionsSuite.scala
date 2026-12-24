package com.histmersion
package util.plugins

import domain.kernel.contribution.Contribution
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
  private val directory = KnownContributions.directory(loaded, KnownContributions.firstParty)

  private def fetcher(id: String): Contribution =
    Contribution(Contribution.Kind.Fetcher, Contribution.Id.lift.rewrapped(Registry.Id.of(id)))

  test("a loaded contribution stands installed by the plugin that registered it"):
    assertEquals(directory.standing(fetcher("oapen")), Contribution.Standing.Installed(Contribution.Plugin("oabooks")))

  test("a first-party contribution that is not loaded stands known, with its plugin"):
    assertEquals(
      directory.standing(fetcher("unpaywall")),
      Contribution.Standing.Known(Contribution.Plugin("oa-unpaywall"))
    )
    assertEquals(directory.standing(fetcher("pmc-text")), Contribution.Standing.Known(Contribution.Plugin("pmc")))

  test("an id no plugin registers and no first-party plugin owns stands not installed, never refused"):
    assertEquals(directory.standing(fetcher("zq-gone")), Contribution.Standing.NotInstalled)
    assertEquals(directory.standing(fetcher("doab")), Contribution.Standing.NotInstalled)

  test("the same id stands per kind: a media collection's wikidata is not the catalogue's"):
    val media = Contribution(Contribution.Kind.Media, Contribution.Id("wikidata"))
    val catalogue = Contribution(Contribution.Kind.Catalogue, Contribution.Id("wikidata"))
    assertEquals(directory.standing(media), Contribution.Standing.Known(Contribution.Plugin("media-wikidata")))
    assertEquals(directory.standing(catalogue), Contribution.Standing.Known(Contribution.Plugin("events-wikidata")))
