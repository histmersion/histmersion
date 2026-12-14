package com.histmersion
package upstreams.wikidata

import plugin.api.{Http, Json, Plugin, Text, WikidataId}

import munit.FunSuite

final class WikidataEntitiesSuite extends FunSuite:
  private def parsed(text: String): Json = Json.parse(text).fold(failure => fail(failure.toString), identity)
  private val fixture = parsed("""{"entities":{
    "Q1":{"claims":{
      "P18":[
        {"rank":"normal","mainsnak":{"snaktype":"value","datavalue":{"value":"B.jpg"}}},
        {"rank":"preferred","mainsnak":{"snaktype":"value","datavalue":{"value":"A.jpg"}}},
        {"rank":"deprecated","mainsnak":{"snaktype":"value","datavalue":{"value":"Old.jpg"}}}],
      "P242":[
        {"rank":"normal","mainsnak":{"snaktype":"somevalue"}},
        {"rank":"normal","mainsnak":{"snaktype":"value","datavalue":{"value":"Map.svg"}}}],
      "P31":[{"mainsnak":{"snaktype":"value","datavalue":{"value":{"id":"Q5"}}}}],
      "P373":[{"mainsnak":{"snaktype":"value","datavalue":{"value":"Crafted category"}}}]}},
    "Q2":{"missing":""}}}""")

  test("entity claims retain rank and order, skip deprecated and non-string values, and read Commons categories"):
    val items = WikidataEntities
      .items(
        fixture,
        Set(WikidataStatement.Property("P18"), WikidataStatement.Property("P242"), WikidataStatement.Property("P31"))
      )
      .fold(f => fail(f.toString), identity)
    assertEquals(items.keySet, Set(WikidataId("Q1")))
    val item = items(WikidataId("Q1"))
    assertEquals(item.statements.map(_.file.plain), Vector("B.jpg", "A.jpg", "Map.svg"))
    assertEquals(item.statements.map(_.preferred.plain), Vector(false, true, false))
    assertEquals(item.commonsCategory.map(_.plain), Some("Crafted category"))
    assertEquals(
      WikidataStatement.best(item.statements, WikidataStatement.BestPer(2)).map(_.file.plain),
      Vector("A.jpg")
    )
    val normal = item.statements.map(s =>
      WikidataStatement(s.property, s.file, WikidataStatement.Preferred(literal = false), s.order)
    )
    assertEquals(WikidataStatement.best(normal, WikidataStatement.BestPer(1)).map(_.file.plain), Vector("B.jpg"))
    assertEquals(WikidataStatement.best(normal, WikidataStatement.BestPer(0)), Vector.empty)

  test("API errors and non-objects fail; absent entity maps give the master's empty result"):
    val bad = Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
    assertEquals(WikidataEntities.items(parsed("""{"error":{"code":"maxlag"}}"""), Set.empty), bad)
    assertEquals(WikidataEntities.items(parsed("[]"), Set.empty), bad)
    assertEquals(WikidataEntities.items(parsed("{}"), Set.empty), Right(Map.empty))

  test("entity-valued claims prefer ranked works, keep normal works and skip deprecated ones"):
    val text = """{"entities":{"Q1":{"claims":{"P1299":[
      {"rank":"normal","mainsnak":{"datavalue":{"value":{"id":"Q2"}}}},
      {"rank":"preferred","mainsnak":{"datavalue":{"value":{"id":"Q3"}}}},
      {"rank":"deprecated","mainsnak":{"datavalue":{"value":{"id":"Q4"}}}}
    ]}}}}"""
    val body = Http.Answer.Body.of(Text.utf8Bytes(text))
    assertEquals(
      WikidataEntities.claims(body, WikidataStatement.Property("P1299")).map(_(WikidataId("Q1"))),
      Right(Vector(WikidataId("Q3"), WikidataId("Q2")))
    )

  test("entity URLs encode ids through the SPI and include only positive maxlag"):
    val api = WikidataEntities.Api("https://wd.example/w/api.php")
    val ids = Vector(WikidataId("Q1"), WikidataId("Q2"))
    assertEquals(
      WikidataEntities.url(api, ids, WikidataEntities.Maxlag(5)).plain,
      "https://wd.example/w/api.php?action=wbgetentities&format=json&formatversion=2&props=claims&ids=Q1%7CQ2&maxlag=5"
    )
    assert(!WikidataEntities.url(api, ids, WikidataEntities.Maxlag(0)).plain.contains("maxlag"))

  test("class mappings keep the first valid class and its label as written"):
    assertEquals(
      WikidataClasses
        .parse(WikidataClasses.WikidataText("Q178561:battle, bad, Q188055:Siege,Q178561:war,Q0:no,Q3:"))
        .map((id, label) => id.plain -> label.plain),
      Vector("Q178561" -> "battle", "Q188055" -> "Siege")
    )
    assertEquals(WikidataClasses.parse(WikidataClasses.WikidataText("")), Vector.empty)
