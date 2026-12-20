package com.histmersion
package config.media

import domain.kernel.rights.Licence
import domain.media.imports.ImportProvider

import munit.FunSuite
import org.ekrich.config.{Config, ConfigFactory}

final class LicenceConfigSuite extends FunSuite:
  private def defaults = ConfigFactory.parseResources("reference.conf")
  private def read(root: Config): LicenceConfig =
    LicenceConfig.settings(root.resolve()).fold(error => fail(error.toString), identity)
  private val reusable = Licence.AllowList("cc0,public-domain,cc-by,cc-by-sa")
  private val museum = Licence.AllowList("cc0,public-domain")
  private val wikidata = ImportProvider.of(ImportProvider.Name("wikidata"))
  private val depicts = ImportProvider.of(ImportProvider.Name("depicts"))
  private val loc = ImportProvider.of(ImportProvider.Name("loc"))
  private val pleiades = ImportProvider.of(ImportProvider.Name("pleiades"))
  private val openContext = ImportProvider.of(ImportProvider.Name("opencontext"))
  private val europeana = ImportProvider.of(ImportProvider.Name("europeana"))
  private val portal = ImportProvider.of(ImportProvider.Name("zq-portal"))

  test("every collection is judged by master's default allowlist"):
    val settings = read(defaults)
    val expected = Vector(
      wikidata -> reusable,
      depicts -> reusable,
      ImportProvider.of(ImportProvider.Name("met")) -> museum,
      ImportProvider.of(ImportProvider.Name("cleveland")) -> museum,
      ImportProvider.of(ImportProvider.Name("aic")) -> museum,
      loc -> Licence.AllowList("public-domain"),
      pleiades -> reusable,
      openContext -> reusable,
      ImportProvider.of(ImportProvider.Name("smithsonian")) -> Licence.AllowList("cc0"),
      europeana -> reusable,
      portal -> reusable,
      ImportProvider.of(ImportProvider.Name("zq-other")) -> reusable
    )
    assertEquals(expected.map((provider, _) => provider -> settings.licences(provider)), expected)

  test("a builtin collection's alias is judged by its canonical collection's allowlist"):
    val settings = read(defaults)
    assertEquals(settings.licences(ImportProvider.of(ImportProvider.Name("commons"))), settings.licences(wikidata))
    assertEquals(
      settings.licences(ImportProvider.of(ImportProvider.Name("Open-Context"))),
      settings.licences(openContext)
    )
    assertEquals(
      settings.licences(ImportProvider.of(ImportProvider.Name("library-of-congress"))),
      Licence.AllowList("public-domain")
    )

  test("a plugin collection falls back to the collections' allowlist, and a builtin keeps its own"):
    val settings =
      read(ConfigFactory.parseString("""histmersion.media.collections.licences = "cc0"""").withFallback(defaults))
    assertEquals(settings.licences(portal), Licence.AllowList("cc0"))
    assertEquals(settings.licences(wikidata), reusable)

  test("a per-collection allowlist replaces the collections' one for that plugin collection only"):
    val settings = read(
      ConfigFactory
        .parseString(
          """histmersion.media.collections { licences = "cc0", per-collection { "zq-portal" = "cc0,cc-by-nc", "met" = "cc-by" } }"""
        )
        .withFallback(defaults)
    )
    assertEquals(settings.licences(portal), Licence.AllowList("cc0,cc-by-nc"))
    assertEquals(settings.licences(ImportProvider.of(ImportProvider.Name("zq-other"))), Licence.AllowList("cc0"))
    assertEquals(settings.licences(ImportProvider.of(ImportProvider.Name("met"))), museum)

  test("the environment keys override the written allowlists"):
    val environment = ConfigFactory.parseString(
      Vector(
        "HISTMERSION_MEDIA_COMMONS_LICENCES = \"cc0,cc-by\"",
        "HISTMERSION_MEDIA_DEPICTS_LICENCES = cc0",
        "HISTMERSION_MEDIA_PLEIADES_LICENCES = public-domain",
        "HISTMERSION_MEDIA_OPEN_CONTEXT_LICENCES = \"cc0,cc-by-nc\"",
        "HISTMERSION_MEDIA_EUROPEANA_LICENCES = gfdl",
        "HISTMERSION_MEDIA_COLLECTIONS_LICENCES = cc-by-sa"
      ).mkString("\n")
    )
    val settings = read(defaults.withFallback(environment))
    assertEquals(
      Vector(wikidata, depicts, pleiades, openContext, europeana, portal).map(settings.licences),
      Vector(
        Licence.AllowList("cc0,cc-by"),
        Licence.AllowList("cc0"),
        Licence.AllowList("public-domain"),
        Licence.AllowList("cc0,cc-by-nc"),
        Licence.AllowList("gfdl"),
        Licence.AllowList("cc-by-sa")
      )
    )

  test("a policy admits opted-in families and never unknown or all-rights-reserved ones"):
    val settings = read(
      ConfigFactory
        .parseString("""histmersion.media.europeana.licences = "cc-by-nc,gfdl,all-rights-reserved,unknown"""")
        .withFallback(defaults)
    )
    assertEquals(settings.policy(europeana).allowed, Set(Licence.Family.CcByNc, Licence.Family.Gfdl))
    assertEquals(settings.policy(loc).allowed, Set(Licence.Family.PublicDomain))

  test("a mistyped allowlist fails with its config path"):
    val outcome = LicenceConfig.settings(
      ConfigFactory.parseString("histmersion.media.met.licences = [1, 2]").withFallback(defaults).resolve()
    )
    assert(outcome.left.toOption.exists(_.toString.contains("met")), outcome.toString)
