package com.histmersion
package plugins.media

import plugin.api.Json

import munit.FunSuite

final class KeyedParsersSuite extends FunSuite:
  private val kit = MediaKit(getClass.getClassLoader)

  test("Smithsonian uses each image's own CC0, preserves order and reads its labelled free-text dates"):
    val items = MediaRecord(kit.json("si-search"))
      .at("response")
      .array("rows")
      .get
      .map(j => SmithsonianCollection.record(j, kit.conf("smithsonian")).toOption.get)
    assertEquals(items.head.key.plain, "fsg_F1909.1185")
    assert(items.head.rights.isRight)
    assert(items.head.imageUrl.exists(_.plain.endsWith("_screen")))
    assert(items.head.thumbUrl.exists(_.plain.endsWith("_thumb")))
    assert(items.head.originalUrl.exists(_.plain.endsWith(".jpg")))
    assertEquals(
      items.map(_.period.map(period => period.start.plain -> period.end.plain)),
      Vector(Some(-1550 -> -1196), Some(1101 -> 1300), Some(-3300 -> -2250))
    )
    val unlabelled = kit.text("si-search.json").replace("\"label\": \"Date\"", "\"label\": \"Period\"")
    assert(
      MediaRecord(Json.parse(unlabelled).toOption.get)
        .at("response")
        .array("rows")
        .get
        .map(row => SmithsonianCollection.record(row, kit.conf("smithsonian")).toOption.get)
        .forall(_.period.isEmpty)
    )
    val revoked = kit.text("si-search.json").replace("\"access\": \"CC0\"", "\"access\": \"Copyright\"")
    val row = MediaRecord(Json.parse(revoked).toOption.get).at("response").array("rows").get.head
    assert(SmithsonianCollection.record(row, kit.conf("smithsonian")).toOption.get.rights.isLeft)
    val excluded = kit.text("si-search.json").replace("\"unit_code\": \"FSG\"", "\"unit_code\": \"NMNHBIRDS\"")
    assert(
      SmithsonianCollection
        .record(
          MediaRecord(Json.parse(excluded).toOption.get).at("response").array("rows").get.head,
          kit.conf("smithsonian")
        )
        .toOption
        .get
        .withheld
        .isDefined
    )

  test("Smithsonian orders levels within each location and preserves the location records' order"):
    val body =
      """{"id":"fixture","content":{"indexedStructured":{"geoLocation":[{"L2":{"content":"first","type":"Region"}},{"L3":{"content":"second","type":"Site"}}]}}}"""
    val item = SmithsonianCollection.record(Json.parse(body).toOption.get, kit.conf("smithsonian")).toOption.get
    assertEquals(item.geography.map(_._2.plain), Vector("first", "second"))

  test("Europeana uses cached thumbnails, numeric years, spatial identities and stated credit"):
    val items = MediaRecord(kit.json("eu-search"))
      .array("items")
      .get
      .map(j => EuropeanaCollection.record(j, kit.conf("europeana"), kit.licences).toOption.get)
    val item = items.head
    assertEquals(item.period.map(_.start.plain), Some(-1250))
    assert(item.imageUrl.exists(_.plain.contains("/thumbnail/v3/400/")))
    assert(item.thumbUrl.exists(_.plain.contains("/thumbnail/v3/200/")))
    assertEquals(item.ids.map((s, i) => s.plain -> i.plain), Vector("geonames" -> "256075"))
    assert(item.geography.exists((_, v) => v.plain == "Mykines"))
    assert(item.rights.exists(_.credit.plain.endsWith("via Europeana, CC BY-SA 4.0")))
    assert(items.last.rights.isLeft)
    assertEquals(
      EuropeanaCollection.thumbnail("hello", 400, kit.conf("europeana")).split("/").last,
      "5d41402abc4b2a76b9719d911017c592.jpg"
    )

  test("Europeana rechecks the full media resource's licence and excluded types"):
    val item = EuropeanaCollection
      .record(MediaRecord(kit.json("eu-search")).array("items").get.head, kit.conf("europeana"), kit.licences)
      .toOption
      .get
    assert(EuropeanaCollection.complete(kit.json("eu-record"), item, kit.conf("europeana"), kit.licences).isRight)
    val revoked = kit.text("eu-record.json").replace("licenses/by-sa/4.0", "licenses/by-nc/4.0")
    assert(
      EuropeanaCollection.complete(Json.parse(revoked).toOption.get, item, kit.conf("europeana"), kit.licences).isLeft
    )
    val typed = kit
      .text("eu-record.json")
      .replace("\"proxies\": [", "\"proxies\": [{\"dcType\": {\"en\": [\"Preserved Specimen\"]}},")
    assert(
      EuropeanaCollection.complete(Json.parse(typed).toOption.get, item, kit.conf("europeana"), kit.licences).isLeft
    )
    assert(
      EuropeanaCollection.complete(Json.parse("{}").toOption.get, item, kit.conf("europeana"), kit.licences).isLeft
    )
