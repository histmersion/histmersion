package com.histmersion
package domain.media.imports

import domain.kernel.rights.Licence
import domain.media.assets.Asset

import munit.FunSuite

final class ImportProviderSuite extends FunSuite:
  test("master aliases resolve to canonical registry entries"):
    val aliases = Vector(
      ImportProvider.Name("") -> ImportProvider.Name("wikidata"),
      ImportProvider.Name(" CoMMons ") -> ImportProvider.Name("wikidata"),
      ImportProvider.Name("wikimedia-commons") -> ImportProvider.Name("wikidata"),
      ImportProvider.Name("depictions") -> ImportProvider.Name("depicts"),
      ImportProvider.Name("wikimedia-commons-depicts") -> ImportProvider.Name("depicts"),
      ImportProvider.Name("met-museum") -> ImportProvider.Name("met"),
      ImportProvider.Name("cma") -> ImportProvider.Name("cleveland"),
      ImportProvider.Name("cleveland-museum") -> ImportProvider.Name("cleveland"),
      ImportProvider.Name("artic") -> ImportProvider.Name("aic"),
      ImportProvider.Name("art-institute-chicago") -> ImportProvider.Name("aic"),
      ImportProvider.Name("library-of-congress") -> ImportProvider.Name("loc"),
      ImportProvider.Name("open-context") -> ImportProvider.Name("opencontext"),
      ImportProvider.Name("oc") -> ImportProvider.Name("opencontext"),
      ImportProvider.Name("si") -> ImportProvider.Name("smithsonian"),
      ImportProvider.Name("smithsonian-open-access") -> ImportProvider.Name("smithsonian")
    )
    aliases.foreach { (asked, expected) =>
      assertEquals(ImportProvider.of(asked).name, expected)
    }

  test("the listing keeps the registered collections and adds each stored check provider no collection serves"):
    val wikidata = ImportProvider.Info(
      provider = ImportProvider.of(ImportProvider.Name("wikidata")),
      title = ImportProvider.Text("Wikimedia Commons"),
      description = ImportProvider.Text("pictures"),
      plugin = ImportProvider.Text("media-wikidata"),
      subjects = ImportProvider.Subjects.Both,
      origin = ImportProvider.Origin.Builtin,
      licences = Licence.AllowList("CC0")
    )
    val listed = ImportProvider.listed(
      Vector(wikidata),
      Vector(
        Asset.Provider("art-institute-chicago") -> ImportCheck.Targets.counted(4L),
        Asset.Provider("wikimedia-commons") -> ImportCheck.Targets.counted(7L),
        Asset.Provider("zq-gone") -> ImportCheck.Targets.counted(2L)
      )
    )
    assertEquals(
      listed,
      Vector(
        ImportProvider.Listed(ImportProvider.Name("wikidata"), Some(wikidata), ImportCheck.Targets.counted(7L)),
        ImportProvider.Listed(ImportProvider.Name("aic"), None, ImportCheck.Targets.counted(4L)),
        ImportProvider.Listed(ImportProvider.Name("zq-gone"), None, ImportCheck.Targets.counted(2L))
      )
    )

  test("Commons collections share assets while keeping distinct checkpoint names"):
    val names = Vector(ImportProvider.Name("wikidata"), ImportProvider.Name("depicts"), ImportProvider.Name("pleiades"))
    val entries = names.map(ImportProvider.of)
    assertEquals(entries.map(_.stored), Vector.fill(3)(Asset.Provider("wikimedia-commons")))
    assertEquals(
      entries.map(_.check),
      Vector(
        Asset.Provider("wikimedia-commons"),
        Asset.Provider("wikimedia-commons-depicts"),
        Asset.Provider("pleiades")
      )
    )

  test("provider discovery keeps builtins first and gives plugin names a code-point total order"):
    val names = Vector(
      ImportProvider.Name("\uD800\uDC00"),
      ImportProvider.Name("met"),
      ImportProvider.Name("a"),
      ImportProvider.Name("wikidata"),
      ImportProvider.Name("\uE000"),
      ImportProvider.Name("commons"),
      ImportProvider.Name("A")
    )
    val providers = ImportProvider.ordered(names)
    assertEquals(
      providers.map(_.name),
      Vector(
        ImportProvider.Name("wikidata"),
        ImportProvider.Name("met"),
        ImportProvider.Name("a"),
        ImportProvider.Name("\uE000"),
        ImportProvider.Name("\uD800\uDC00")
      )
    )
    val custom = ImportProvider.of(ImportProvider.Name(" zq-own "))
    assertEquals(custom.check, Asset.Provider("zq-own"))
    assertEquals(custom.stored, Asset.Provider("zq-own"))
    assertEquals(ImportProvider.origin(custom.name), ImportProvider.Origin.Plugin)
    assertEquals(ImportProvider.origin(ImportProvider.Name("commons")), ImportProvider.Origin.Builtin)

  test("synchronous target limits retain master's fallback and clamping"):
    val fallback = ImportTarget.Limit(50)
    val maximum = ImportTarget.Limit(500)
    assertEquals(ImportTarget.Limit.bound(None, fallback = fallback, maximum = maximum), fallback)
    assertEquals(
      ImportTarget.Limit.bound(Some(ImportTarget.Limit(0)), fallback = fallback, maximum = maximum),
      fallback
    )
    assertEquals(
      ImportTarget.Limit.bound(Some(ImportTarget.Limit(700)), fallback = fallback, maximum = maximum),
      maximum
    )
    assertEquals(
      ImportTarget.Limit.bound(Some(ImportTarget.Limit(3)), fallback = fallback, maximum = maximum),
      ImportTarget.Limit(3)
    )
    assert(summon[Ordering[ImportTarget.Limit]].gt(ImportTarget.Limit.unbounded, maximum))

  test("known providers retain every builtin and totally order additional canonical names"):
    val providers = ImportProvider.known(
      Vector(
        ImportProvider.Name("zq-search"),
        ImportProvider.Name(" CoMMons "),
        ImportProvider.Name("zq-own"),
        ImportProvider.Name("\uD800\uDC00"),
        ImportProvider.Name("\uE000")
      )
    )
    assertEquals(providers.take(10), ImportProvider.known(Vector.empty))
    assertEquals(
      providers.drop(10).map(_.name),
      Vector(
        ImportProvider.Name("zq-own"),
        ImportProvider.Name("zq-search"),
        ImportProvider.Name("\uE000"),
        ImportProvider.Name("\uD800\uDC00")
      )
    )
