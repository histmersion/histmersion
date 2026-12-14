package com.histmersion
package plugins.media

import plugin.api.{Json, MediaItem}

import munit.FunSuite

final class PortalParsersSuite extends FunSuite:
  private val kit = MediaKit(getClass.getClassLoader)
  private def records(name: String): Vector[MediaItem] =
    MediaRecord(kit.json(name))
      .array("oc-api:has-results")
      .get
      .map(j => OpenContextCollection.record(j, kit.conf("opencontext"), kit.licences).toOption.get)

  test("Open Context keeps numeric dating, exact gazetteer ids and site context ahead of regions"):
    val items = records("oc-search")
    val item = items(1)
    assertEquals(item.key.plain, "f589a368-62ed-43df-5738-4c84d2f5f765")
    assertEquals(item.period.map(p => p.start.plain -> p.end.plain), Some(-200 -> 360))
    assertEquals(item.ids.map((s, i) => s.plain -> i.plain), Vector("pleiades" -> "697725"))
    assertEquals(item.geography.head._2.plain, "Upper Temenos")
    assert(item.geography.exists((_, v) => v.plain == "Petra Great Temple"))
    assert(!item.geography.exists((_, v) => v.plain.startsWith("Trench")))
    assert(item.rights.exists(_.credit.plain.endsWith("CC BY 4.0")))
    assert(items.last.withheld.isDefined)

  test("Open Context credits fall back to the canonical licence id when the label is absent"):
    val body =
      """{"uri":"https://opencontext.org/media/f589a368-62ed-43df-5738-4c84d2f5f765","License [URI]":["https://creativecommons.org/licenses/by/4.0/"]}"""
    val item =
      OpenContextCollection.record(Json.parse(body).toOption.get, kit.conf("opencontext"), kit.licences).toOption.get
    assert(item.rights.exists(_.credit.plain.endsWith("CC-BY-4.0")))

  test("Open Context completes preview and original, rechecking licence and human remains"):
    val item = records("oc-search")(1)
    val completed = OpenContextCollection.complete(kit.json("oc-media"), item, kit.licences).toOption.get
    assert(completed.imageUrl.exists(_.plain.contains("ia-previews")))
    assert(completed.originalUrl.isDefined)
    val revoked = kit
      .text("oc-media.json")
      .replace("https://creativecommons.org/licenses/by/4.0/", "https://creativecommons.org/licenses/by-nc/4.0/")
      .replace("https://creativecommons.org/licenses/by/4.0\"", "https://creativecommons.org/licenses/by-nc/4.0\"")
    assert(OpenContextCollection.complete(Json.parse(revoked).toOption.get, item, kit.licences).isLeft)
    assert(
      OpenContextCollection
        .complete(
          Json.parse("""{"category":"oc-gen:image","dc-terms:subject":[{"label":"human remains"}]}""").toOption.get,
          item,
          kit.licences
        )
        .isLeft
    )
    assert(OpenContextCollection.complete(Json.parse("{}").toOption.get, item, kit.licences).isLeft)

  test("Pleiades keeps linked files in record order and counts Flickr, categories and unsupported pictures"):
    val links = PleiadesPictures.links(kit.json("pleiades-place")).toOption.get
    assertEquals(
      links.flatMap(_._2.toOption).map(_.plain),
      Vector("File:Zygouries-General plan of the excavations.jpg")
    )
    assertEquals(links.count(_._2.isLeft), 3)
    assertEquals(
      PleiadesPictures.classify("https://commons.wikimedia.org/wiki/File:A%2BB_C.jpg").flatMap(_.toOption).map(_.plain),
      Some("File:A+B C.jpg")
    )
    assertEquals(PleiadesPictures.classify("https://evilwikimedia.org/wiki/File:A.jpg").flatMap(_.toOption), None)
    assert(
      PleiadesPictures
        .classify("https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/A.jpg/200px-A.jpg")
        .exists(_.exists(_.plain == "File:A.jpg"))
    )
    assertEquals(PleiadesPictures.links(Json.parse("{}").toOption.get).isLeft, true)

  test("language-aware fields prefer English, descend arrays and retain distinct values"):
    val row = MediaRecord(
      Json
        .parse(
          """{"title":{"el":["Greek"],"def":["Fallback"],"en":["English","English"]},"places":[{"def":"Mykines"}]}"""
        )
        .toOption
        .get
    )
    assertEquals(row.languages("title"), Vector("English", "Fallback", "Greek"))
    assertEquals(row.languages("places"), Vector("Mykines"))
