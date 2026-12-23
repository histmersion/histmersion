package com.histmersion
package server

import config.media.LicenceConfig
import domain.kernel.rights.{Attribution, Licence}
import domain.media.imports.ImportProvider
import kernel.boundary.text.Show.shown
import plugin.api.{Licence as PluginLicence, MediaRights}
import util.plugins.HostLicences

import munit.FunSuite
import org.ekrich.config.{Config, ConfigFactory}

final class MediaLicencesSuite extends FunSuite:
  import MediaLicencesSuite.*

  private def statement(text: String): Licence.Statement = Licence.Statement.from(text)
  private def url(text: String): Licence = Licence.Url.from(text).fold(Licence.unknown(statement(text)))(Licence.ofUrl)
  private def id(licence: Licence): Option[String] = licence.id.map(_.shown)
  private def family(licence: Licence): String = Licence.Family.wire(licence.family).shown
  private def host(read: PluginLicence.Read): (Option[String], String, Boolean) =
    (read.id.map(_.plain), read.family.plain, read.attribution == PluginLicence.Read.Attribution.Required)
  private def domain(licence: Licence): (Option[String], String, Boolean) =
    (id(licence), family(licence), licence.family.needsAttribution)

  test("the host reads every name, URL and list of statements exactly as the domain classifies it"):
    val reader = new HostLicences
    names.foreach((text, _) =>
      assertEquals(host(reader.readName(PluginLicence.of(text))), domain(Licence.classify(statement(text))), text)
    )
    urls.foreach((text, _) => assertEquals(host(reader.readUrl(PluginLicence.of(text))), domain(url(text)), text))
    lists.foreach(texts =>
      assertEquals(
        host(reader.readFirst(texts.map(PluginLicence.of))),
        domain(Licence.firstKnown(texts.toList.map(statement))),
        texts.toString
      )
    )

  test("names and URLs fall in their families; a URL is no name, and only known families need or waive credit"):
    names.foreach { (text, expected) =>
      val read = Licence.classify(statement(text))
      assertEquals(family(read), expected, text)
      assertEquals(read.family.isPublicDomain, Set("cc0", "public-domain")(expected), text)
      assertEquals(Licence.classify(statement(s"  $text  ")), read, text)
    }
    urls.foreach((text, expected) => assertEquals(family(url(text)), expected, text))
    assertEquals(
      lists.map(texts => family(Licence.firstKnown(texts.toList.map(statement)))),
      Vector("cc0", "unknown", "unknown", "cc-by-nc")
    )
    assertEquals(
      family(Licence.parse(machine = Some(statement("nonsense")), short = Some(statement("CC BY 2.0")))),
      "cc-by"
    )
    assertEquals(family(Licence.parse(machine = None, short = Some(statement("Public domain")))), "public-domain")
    assertEquals(family(Licence.parse(machine = None, short = None)), "unknown")

  test("an allowlist admits exactly the reusable families it names, whatever its spacing or case"):
    Vector(
      "cc0,public-domain,cc-by,cc-by-sa" -> Set("cc0", "public-domain", "cc-by", "cc-by-sa"),
      " CC-BY , gfdl ,all-rights-reserved,unknown,bogus" -> Set("cc-by", "gfdl"),
      "" -> Set.empty[String],
      ",,," -> Set.empty[String]
    ).foreach { (csv, expected) =>
      val admitted = Licence.AllowList.families(Licence.AllowList.from(csv))
      assertEquals(admitted.map(Licence.Family.wire(_).shown), expected, csv)
      Licence.Family.values.foreach(candidate =>
        assertEquals(
          !candidate.never && admitted(candidate),
          expected(Licence.Family.wire(candidate).shown),
          s"$csv ${Licence.Family.wire(candidate).shown}"
        )
      )
    }

  test("a configured allowlist replaces only its own collection's, and never admits reserved rights"):
    val reference = ConfigFactory.parseResources("reference.conf")
    val changes = ConfigFactory.parseString("""histmersion.media {
      commons.licences = "cc0,cc-by"
      europeana.licences = "gfdl,all-rights-reserved"
      collections { licences = "cc0", per-collection { "zq-portal" = "cc0,cc-by-nc" } }
    }""")
    def policy(root: Config): LicenceConfig =
      LicenceConfig.settings(root.resolve()).fold(error => fail(error.toString), identity)
    val defaults = policy(reference)
    val configured = policy(changes.withFallback(reference))
    def admitted(settings: LicenceConfig, name: ImportProvider.Name): Set[String] =
      val provider = ImportProvider.of(name)
      Licence.Family.values.toSet
        .filter(candidate => !candidate.never && settings.policy(provider).allowed(candidate))
        .map(Licence.Family.wire(_).shown)
    val wikidata = ImportProvider.Name("wikidata")
    val europeana = ImportProvider.Name("europeana")
    val portal = ImportProvider.Name("zq-portal")
    assertEquals(admitted(configured, wikidata), Set("cc0", "cc-by"))
    assertEquals(admitted(configured, europeana), Set("gfdl"))
    assertEquals(admitted(configured, portal), Set("cc0", "cc-by-nc"))
    assertEquals(admitted(configured, ImportProvider.Name("zq-other")), Set("cc0"))
    Vector(
      ImportProvider.Name("met"),
      ImportProvider.Name("cleveland"),
      ImportProvider.Name("aic"),
      ImportProvider.Name("loc"),
      ImportProvider.Name("smithsonian")
    ).foreach(name => assertEquals(admitted(configured, name), admitted(defaults, name), name.shown))
    Vector(wikidata, europeana, portal).foreach(name =>
      assertEquals(admitted(defaults, name), Set("cc0", "public-domain", "cc-by", "cc-by-sa"), name.shown)
    )

  test("a stated attribution trims its parts, takes a licence from a known URL, and refuses a blank credit"):
    val reader = new HostLicences
    def stated(rights: Rights) =
      reader.stated(
        MediaRights(
          PluginLicence.of(rights.licence),
          rights.link.map(MediaRights.Url.of),
          rights.author.map(MediaRights.Author.of),
          MediaRights.Credit.of(rights.credit)
        )
      )
    def parts(value: Attribution): (String, Option[String], Option[String], String) =
      (family(value.licence), value.licenceUrl.map(_.shown), value.author.map(_.shown), value.credit.shown)
    assertEquals(
      stated(
        Rights(licence = "CC BY-SA 4.0", link = None, author = Some(" Zq Photographer "), credit = " Zq, CC BY-SA ")
      ).map(parts),
      Right(("cc-by-sa", None, Some("Zq Photographer"), "Zq, CC BY-SA"))
    )
    val byUrl = "https://creativecommons.org/licenses/by/3.0/"
    assertEquals(
      stated(Rights(licence = "see the licence", link = Some(byUrl), author = None, credit = "Zq")).map(parts),
      Right(("cc-by", Some(byUrl), None, "Zq"))
    )
    assertEquals(
      stated(
        Rights(licence = "see the licence", link = Some("https://zq.example/terms"), author = None, credit = "Zq")
      ).map(parts),
      Right(("unknown", Some("https://zq.example/terms"), None, "Zq"))
    )
    assertEquals(
      stated(Rights(licence = "cc0", link = Some(" "), author = Some(""), credit = "Zq")).map(parts),
      Right(("cc0", None, None, "Zq"))
    )
    assert(stated(Rights(licence = "cc-by-4.0", link = None, author = None, credit = "  ")).isLeft)
    assertEquals(
      stated(Rights(licence = "All rights reserved", link = None, author = None, credit = "Zq Museum")).map(parts),
      Right(("all-rights-reserved", None, None, "Zq Museum"))
    )

object MediaLicencesSuite:
  final case class Rights(licence: String, link: Option[String], author: Option[String], credit: String)

  def names: Vector[(String, String)] = Vector(
    "" -> "unknown",
    "   " -> "unknown",
    "cc0" -> "cc0",
    "CC0 1.0" -> "cc0",
    "cc-zero" -> "cc0",
    "pd" -> "public-domain",
    "PD-old" -> "public-domain",
    "Public domain" -> "public-domain",
    "public-domain-mark" -> "public-domain",
    "PDM" -> "public-domain",
    "CC BY 4.0" -> "cc-by",
    "cc-by" -> "cc-by",
    "CC BY-SA 3.0 de" -> "cc-by-sa",
    "CC_BY_SA_2.5" -> "cc-by-sa",
    "CC BY-NC 4.0" -> "cc-by-nc",
    "cc-by-nc-sa-2.5" -> "cc-by-nc-sa",
    "cc-by-nd-2.0-fr" -> "cc-by-nd",
    "cc-by-nc-nd-3.0-us" -> "cc-by-nc-nd",
    "GFDL-1.2" -> "gfdl",
    "gfdl-self" -> "gfdl",
    "arr" -> "all-rights-reserved",
    "All rights reserved" -> "all-rights-reserved",
    "copyrighted" -> "all-rights-reserved",
    "© Zq Museum" -> "all-rights-reserved",
    "Attribution" -> "unknown",
    "unknown-licence" -> "unknown",
    "https://creativecommons.org/licenses/by/4.0/" -> "unknown"
  )

  def urls: Vector[(String, String)] = Vector(
    "" -> "unknown",
    "https://creativecommons.org/licenses/by-sa/4.0" -> "cc-by-sa",
    "http://www.creativecommons.org/licenses/by/3.0/de/" -> "cc-by",
    "https://creativecommons.org/licenses/by-nc/4.0/deed.en" -> "cc-by-nc",
    "https://creativecommons.org/licenses/by-nc-sa/2.0/fr/deed.fr" -> "cc-by-nc-sa",
    "https://creativecommons.org/licenses/by-nd/2.5" -> "cc-by-nd",
    "https://creativecommons.org/publicdomain/zero/1.0/" -> "cc0",
    "https://creativecommons.org/publicdomain/mark/1.0/" -> "public-domain",
    "HTTPS://CreativeCommons.org/publicdomain/zero/1.0/deed.de" -> "cc0",
    "https://rightsstatements.org/vocab/InC/1.0/" -> "unknown",
    "https://creativecommons.org/licenses/by/x/" -> "unknown",
    "not a url" -> "unknown"
  )

  def lists: Vector[Vector[String]] =
    Vector(Vector("x", "cc0"), Vector("", " ", "y"), Vector.empty, Vector("CC BY-NC 4.0", "cc-by-4.0"))
