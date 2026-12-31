package com.histmersion
package server

import api.kernel.time.Year
import api.research.articles.Slug
import api.research.exchange.Payload
import domain.research.articles.Article
import kernel.boundary.text.Show.shown
import server.data.Contributions
import util.data.exchange.{Entry, Kind}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.UUID

import scala.io.{Codec, Source}

final class ResearchExchangeContractSuite extends FunSuite:
  test("the exchange payload goldens remain byte-identical to pinned master"):
    assertEquals(
      ResearchOracle.digest(ResearchOracle.resource("exchange.txt")),
      "36994a9cc3e2dcd46cdfa9c0f3c4395462ca55e9b9b6a8800aa56fe7cb3e9085"
    )
    assertEquals(
      ResearchOracle.digest(ResearchOracle.resource("links.txt")),
      "8b180e837f48b2125f97404fb4734b5816cc9f78e546d86507a84e7e51c6a644"
    )

  private def fixture(name: String): String =
    val source = Source.fromResource(s"contract/research/$name")(using Codec.UTF8)
    try source.mkString
    finally source.close()

  test("the import contract fixtures preserve inclusive periods, array values, parent UIDs and alias clocks"):
    val article = readFromString[Payload.Article](fixture("article.json"))
    val alias = readFromString[Payload.Alias](fixture("alias.json"))
    val version = readFromString[Payload.Version](fixture("version.json"))
    assertEquals(article.period.flatMap(_.start), Some(Year(-1200L)))
    assertEquals(article.period.flatMap(_.end), Some(Year(-1100L)))
    assertEquals(article.tags.map(_.shown), Vector("stone, brick", "Δ"))
    assertEquals(article.regions.map(_.shown), Vector("north, east"))
    assertEquals(alias.articleUid, article.uid)
    assertEquals(version.articleUid, article.uid)
    assertEquals(alias.alias, Slug("former-walls"))
    assert(alias.createdAt != article.updatedAt)

  test("the retained UTF-8 body fixture pins real hash and byte length and distinguishes the two version clocks"):
    val version = readFromString[Payload.Version](fixture("version.json"))
    val bytes = fixture("version-body.txt").getBytes(UTF_8)
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes).map(byte => f"${byte & 0xff}%02x").mkString
    assertEquals(bytes.length, 27)
    assertEquals(version.bodySha256.shown, digest)
    assert(version.versionOf != version.updatedAt)

  private def records(file: String, section: String, entry: String): Vector[Json] =
    val blocks =
      ResearchOracle.blocks(file).dropWhile(_.heading != section).drop(1).takeWhile(!_.heading.startsWith("# "))
    val selected = blocks
      .find(_.heading.startsWith(s"== entities/$entry.ndjson"))
      .getOrElse(fail(s"missing $file $section $entry"))
    selected.body.linesIterator.filter(_.startsWith("{")).map(DataOracle.json).toVector

  private def expanded(value: Json): Json = value match
    case Json.Str("TS")     => Json.Str("2026-12-06T10:15:30.123456Z")
    case Json.Str("DIGEST") => Json.Str("a" * 64)
    case Json.Str(text) if text == "UUID" || text.startsWith("article:") || text.startsWith("instance:") =>
      Json.Str(UUID.nameUUIDFromBytes(text.getBytes(UTF_8)).toString)
    case Json.Arr(values) => Json.Arr(values.map(expanded))
    case Json.Obj(fields) => Json.Obj(JsonObject(fields.fields.map((name, field) => name -> expanded(field))))
    case other            => other

  private def encoded(value: Json): String = writeToString(expanded(value))

  test("typed article, version and alias goldens pin master's whole and since payloads without exchange execution"):
    Vector("# lib, whole" -> 4, "# lib, since the shared history" -> 3).foreach { (section, size) =>
      val articles = records(file = "exchange", section = section, entry = "articles")
      val typed = articles.map(line => readFromString[Payload.Article](encoded(line)))
      assertEquals(typed.size, size)
      assertEquals(
        typed.map(_.slug).toSet,
        (if size == 4 then Set(Slug("zr_dynasty")) else Set.empty[Slug]) ++
          Set(Slug("zr_walls"), Slug("zr_harbour"), Slug("zr_lib_only"))
      )
      val allowed = Set(
        "uid",
        "origin",
        "slug",
        "title",
        "kind",
        "body",
        "summary",
        "tags",
        "regions",
        "period",
        "updatedAt",
        "rev",
        "creator"
      )
      articles.foreach(line =>
        assert(
          DataOracle
            .json(writeToString(line))
            .asObject
            .toVector
            .flatMap(_.fields.map(_._1))
            .forall(allowed)
        )
      )
      assert(
        articles.forall(line =>
          line.asObject.exists(fields =>
            fields("coverage_filter").isEmpty &&
              fields("coverageFilter").isEmpty && fields("coverageReasons").isEmpty && fields("ledger").isEmpty
          )
        )
      )
      val versions =
        records(file = "exchange", section = section, entry = "article-versions").map(line =>
          readFromString[Payload.Version](encoded(line))
        )
      assertEquals(versions.size, 2)
      assert(versions.forall(version => typed.exists(_.uid == version.articleUid)))
      val aliases =
        records(file = "exchange", section = section, entry = "article-aliases").map(line =>
          readFromString[Payload.Alias](encoded(line))
        )
      assertEquals(aliases.map(_.alias), Vector(Slug("zr_kings")))
      assertEquals(
        aliases.map(_.articleUid),
        records(file = "exchange", section = "# lib, whole", entry = "articles")
          .map(line => readFromString[Payload.Article](encoded(line)))
          .filter(_.slug == Slug("zr_dynasty"))
          .map(_.uid)
      )
    }

  test("the link-collision golden keeps renamed source text and does not invent an article alias"):
    val articles =
      records(file = "links", section = "# lib, whole", entry = "articles").map(line =>
        readFromString[Payload.Article](encoded(line))
      )
    assertEquals(
      articles.map(_.slug).toSet,
      Set(Slug("zr_walls"), Slug("zr_harbour"), Slug("zr_kings"), Slug("zr_tin"))
    )
    val tin = articles.find(_.slug == Slug("zr_tin")).getOrElse(fail("tin"))
    assert(tin.body.shown.contains("[[zrdelta2011_survey]]"))
    assert(tin.body.shown.contains("[[zrzeta2020_tin]]"))
    assertEquals(records(file = "links", section = "# lib, whole", entry = "article-aliases"), Vector.empty)
    assertEquals(
      records(file = "links", section = "# lib, whole", entry = "article-versions")
        .map(line => readFromString[Payload.Version](encoded(line)))
        .size,
      1
    )

  test(
    "source relinking preserves link suffixes, escaped prose and figure syntax through research's existing primitive"
  ):
    val body =
      Article.Body("See [[old2020_work#Passage|the work]], [[old2020_work]], \\[[old2020_work]] and ![[old2020_work]].")
    assertEquals(
      body.retargeted(Article.Target("old2020_work"), Article.Target("new2021_work")),
      Some(
        Article.Body(
          "See [[new2021_work#Passage|the work]], [[new2021_work]], \\[[new2021_work]] and ![[old2020_work]]."
        )
      )
    )

  test("the declared import stages leave alias-before-derived-links and source-before-article orchestration to M8"):
    val registry = Contributions.registry.getOrElse(fail("registry"))
    val research = registry.carried.filter(_._1.shown == "research").map(_._2)
    assertEquals(research.flatMap(_.record).toSet, Set(Kind.Article, Kind.ArticleVersion))
    assertEquals(
      research.flatMap(_.steps).map(step => (step.stage, step.rank)),
      Vector(
        Entry.Stage.Rows -> Entry.Rank(40),
        Entry.Stage.Rows -> Entry.Rank(43),
        Entry.Stage.Derived -> Entry.Rank(201),
        Entry.Stage.Rows -> Entry.Rank(45),
        Entry.Stage.Rows -> Entry.Rank(44),
        Entry.Stage.Rows -> Entry.Rank(46)
      )
    )
    assert(
      ResearchOracle.ledger
        .filter(_.owner == "M8")
        .forall(entry => entry.status == "notYet" || entry.status == "retired" || ResearchOracle.creditedByM8(entry))
    )
