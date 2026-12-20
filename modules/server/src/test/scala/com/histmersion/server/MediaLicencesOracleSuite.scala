package com.histmersion
package server

import config.media.LicenceConfig
import domain.kernel.rights.{Attribution, Licence}
import domain.media.imports.ImportProvider
import kernel.boundary.text.Show.shown
import plugin.api.{Licence as PluginLicence, MediaRights}
import util.plugins.HostLicences

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

final class MediaLicencesOracleSuite extends FunSuite:
  private def oracle: String =
    val stream = getClass.getResourceAsStream("/oracle/media/licences.txt")
    try String(stream.readAllBytes(), UTF_8)
    finally stream.close()

  private def sections: Vector[Vector[String]] =
    oracle.linesIterator.toVector.foldLeft(Vector.empty[Vector[String]]) { (blocks, line) =>
      if line.startsWith("# ") then blocks :+ Vector(line)
      else blocks.init :+ (blocks.last :+ line)
    }

  private val collections = Vector(
    ImportProvider.Name("wikidata"),
    ImportProvider.Name("depicts"),
    ImportProvider.Name("met"),
    ImportProvider.Name("cleveland"),
    ImportProvider.Name("aic"),
    ImportProvider.Name("loc"),
    ImportProvider.Name("pleiades"),
    ImportProvider.Name("opencontext"),
    ImportProvider.Name("smithsonian"),
    ImportProvider.Name("europeana"),
    ImportProvider.Name("zq-portal"),
    ImportProvider.Name("zq-other")
  )

  private def parsed(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)
  private def string(text: String): String = parsed(text).asString.getOrElse(fail(text))
  private def json(text: String): String = writeToString(Json.fromString(text))(using JsonCodec.jsonValueCodec)
  private def optional(text: Option[String]): String = text.fold("null")(json)
  private def licence(licence: Licence): String =
    s"${licence.id.fold("")(_.shown)}|${Licence.Family.wire(licence.family).shown}"
  private def family(family: Licence.Family): String = Licence.Family.wire(family).shown
  private def host(read: PluginLicence.Read): String =
    s"${read.id.fold("")(_.plain)}|${read.family.plain}|${read.attribution == PluginLicence.Read.Attribution.Required}"
  private def csv(text: String): Set[Licence.Family] = Licence.AllowList.families(Licence.AllowList.from(text))
  private def allowed(family: Licence.Family, families: Set[Licence.Family]): Boolean =
    !family.never && families(family)
  private def statement(text: String): Licence.Statement = Licence.Statement.from(text)
  private def url(text: String): Licence = Licence.Url.from(text).fold(Licence.unknown(statement(text)))(Licence.ofUrl)
  private def attribution(value: Attribution): String =
    s"${licence(value.licence)} url=${optional(value.licenceUrl.map(_.shown))} author=${optional(value.author.map(_.shown))} credit=${json(value.credit.shown)}"

  private def answered(section: Vector[String])(answer: String => String): String =
    (section.head +: section.tail.map(line => s"${line.split(" → ", 2).head} → ${answer(line.split(" → ", 2).head)}"))
      .mkString("", "\n", "\n")

  test("the licence capture is the unchanged pinned master answer"):
    val digest =
      MessageDigest.getInstance("SHA-256").digest(oracle.getBytes(UTF_8)).map(b => f"${b & 0xff}%02x").mkString
    assertEquals(digest, "9f3e596fe221b1180bbaa8b3d0237beb1f5f900f19634d68b0847a0c039a0a7b")
    assertEquals(sections.size, 7)

  test("classification of every statement matches the capture, with the host's read"):
    val reader = new HostLicences
    val section = sections(0)
    assertNoDiff(
      answered(section) { input =>
        val text = string(input)
        val read = Licence.classify(statement(text))
        s"${licence(read)} · ${read.family.needsAttribution} · ${read.family.isPublicDomain} · ${Licence
            .allowed(read, csv("cc0,public-domain,cc-by,cc-by-sa"))} · ${host(reader.readName(PluginLicence.of(text)))}"
      },
      section.mkString("", "\n", "\n")
    )

  test("every licence URL reads as the capture, with the host's read"):
    val reader = new HostLicences
    val section = sections(1)
    assertNoDiff(
      answered(section)(input =>
        s"${licence(url(string(input)))} · ${host(reader.readUrl(PluginLicence.of(string(input))))}"
      ),
      section.mkString("", "\n", "\n")
    )

  test("machine and short statements, and the first known of several, read as the capture"):
    val reader = new HostLicences
    val section = sections(2)
    assertNoDiff(
      answered(section) { input =>
        val first = input.startsWith("[")
        val items = parsed(if first then input else s"[$input]").asArray.getOrElse(fail(input)).toVector
        val statements = items.map(_.asString.map(statement))
        if first then
          val read = reader.readFirst(items.flatMap(_.asString).map(PluginLicence.of))
          s"${licence(Licence.firstKnown(statements.flatten.toList))} · ${read.id.fold("")(_.plain)}|${read.family.plain}"
        else licence(Licence.parse(machine = statements.head, short = statements(1)))
      },
      section.mkString("", "\n", "\n")
    )

  test("every allowlist admits the captured families and never unknown or all-rights-reserved"):
    val families = Licence.Family.values.toVector
    val section = sections(3)
    assertNoDiff(
      answered(section) { input =>
        val admitted = csv(string(input))
        s"${admitted.toVector.map(family).sorted.mkString(",")} · ${families
            .map(f => s"${family(f)}=${allowed(f, admitted)}")
            .mkString(" ")}"
      },
      section.mkString("", "\n", "\n")
    )

  test("each collection is judged by the captured default and configured allowlists"):
    val reference = ConfigFactory.parseResources("reference.conf")
    val changes = ConfigFactory.parseString("""histmersion.media {
      commons.licences = "cc0,cc-by"
      met.licences = "public-domain"
      open-context.licences = "cc0,public-domain,cc-by,cc-by-sa,cc-by-nc"
      europeana.licences = "gfdl,all-rights-reserved"
      collections { licences = "cc0", per-collection { "zq-portal" = "cc0,cc-by-nc" } }
    }""")
    val policies = Vector(reference, changes.withFallback(reference)).map(root =>
      LicenceConfig.settings(root.resolve()).fold(error => fail(error.toString), identity)
    )
    val families = Licence.Family.values.toVector
    assertEquals(sections(4).size, 25)
    assertNoDiff(
      answered(sections(4)) { input =>
        val scenario = input.takeWhile(_ != ' ')
        val settings = policies(Vector("defaults", "configured").indexOf(scenario))
        val asked = input.drop(scenario.length + 1).takeWhile(_ != ':')
        val provider =
          ImportProvider.of(collections.find(_.shown == asked).getOrElse(fail(s"unknown collection $asked")))
        assertEquals(settings.licences(provider).shown, string(input.drop(input.indexOf(':') + 2)))
        families.filter(f => allowed(f, settings.policy(provider).allowed)).map(family).mkString(",")
      },
      sections(4).mkString("", "\n", "\n")
    )

  test("stated and host attributions preserve precedence, trimming, credit refusal and document URLs"):
    val inputs = Vector(
      ("CC BY-SA 4.0", None, Some(" Zq Photographer "), " Zq, CC BY-SA "),
      ("https://creativecommons.org/publicdomain/zero/1.0/", None, None, "Zq Museum"),
      ("see the licence", Some("https://creativecommons.org/licenses/by/3.0/"), None, "Zq"),
      ("see the licence", Some("https://zq.example/terms"), None, "Zq"),
      ("cc0", Some(" "), Some(""), "Zq"),
      ("cc-by-4.0", None, None, "  "),
      ("All rights reserved", None, None, "Zq Museum")
    )
    val reader = new HostLicences
    val stated = inputs.map { (licence, url, author, credit) =>
      val rights = MediaRights(
        PluginLicence.of(licence),
        url.map(MediaRights.Url.of),
        author.map(MediaRights.Author.of),
        MediaRights.Credit.of(credit)
      )
      val answer = reader.stated(rights).fold(_ => "refused: credit is required", attribution)
      s"${json(licence)} ${optional(url)} → $answer"
    }
    assertNoDiff(stated.mkString("", "\n", "\n"), sections(5).tail.mkString("", "\n", "\n"))
    val credit = Attribution.Credit.from("Zq").getOrElse(fail("credit"))
    val cc0Credit = Attribution.Credit.from("Zq, CC0").getOrElse(fail("credit"))
    val museumCredit = Attribution.Credit.from("Zq Museum").getOrElse(fail("credit"))
    val own = Vector(
      Attribution.cc0(
        Attribution.Author.from("Zq"),
        cc0Credit,
        Licence.Url("https://creativecommons.org/publicdomain/zero/1.0/")
      ),
      Attribution.publicDomain(
        None,
        museumCredit,
        Some(Licence.Url("https://creativecommons.org/publicdomain/mark/1.0/"))
      ),
      Attribution.publicDomain(Attribution.Author.from("Zq"), credit, None)
    ).map(attribution)
    assertNoDiff(own.mkString("", "\n", "\n"), sections(6).tail.mkString("", "\n", "\n"))
