package com.histmersion
package plugins.media

import plugin.api.{Json, Licence, MediaItem}

import munit.FunSuite

final class CommonsParsersSuite extends FunSuite:
  private val kit = MediaKit(getClass.getClassLoader)

  test("Commons reads the first known licence, attribution HTML, restrictions and missing files"):
    val records = Commons.records(kit.json("imageinfo"), kit.licences).toOption.get
    val items = records.values.flatMap(_.toOption).toVector
    assert(items.exists(_.rights.exists(_.licence.plain == "CC-BY-SA-2.5")))
    assert(items.exists(_.withheld.exists(_.plain == "no author to credit")))
    assert(items.exists(_.withheld.exists(_.plain == "marked non-free on Commons")))
    assert(records.values.exists(_.isLeft))
    assert(items.forall(_.period.isEmpty))

  test("Commons normalizes titles and aliases while retaining the source description URL"):
    assertEquals(Commons.title("file:a_b.jpg").plain, "File:A b.jpg")
    val body =
      """{"query":{"normalized":[{"from":"File:Alias.jpg","to":"File:Real.jpg"}],"pages":[{"title":"File:Real.jpg","imageinfo":[{"url":"https://upload.wikimedia.org/a.jpg?utm_source=x&size=3","descriptionurl":"https://commons.wikimedia.org/wiki/File:Real.jpg","extmetadata":{"License":{"value":"cc-by-4.0"},"Artist":{"value":"<b>Artist &amp; Author</b>"}}}]}]}}"""
    val records = Commons.records(Json.parse(body).toOption.get, kit.licences).toOption.get
    val item = records(MediaItem.Key("File:Alias.jpg")).toOption.get
    assertEquals(item, records(MediaItem.Key("File:Real.jpg")).toOption.get)
    assertEquals(item.rights.toOption.get.author.map(_.plain), Some("Artist & Author"))
    assertEquals(item.imageUrl.map(_.plain), Some("https://upload.wikimedia.org/a.jpg?size=3"))

  test("Commons never turns an unknown, ARR or unattributed licence into a reusable picture"):
    def item(statement: String, extra: String) =
      Commons
        .record(
          Json
            .parse(
              s"""{"url":"https://upload.wikimedia.org/a.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:A.jpg","extmetadata":{"License":{"value":"$statement"}$extra}}"""
            )
            .toOption
            .get,
          MediaItem.Key("File:A.jpg"),
          kit.licences
        )
        .toOption
        .get
    assert(item(statement = "arr", extra = "").withheld.isDefined)
    assert(item(statement = "unknown", extra = "").withheld.isDefined)
    assert(item(statement = "cc-by-4.0", extra = "").withheld.isDefined)
    assert(item(statement = "cc0", extra = "").withheld.isEmpty)
    val nc = item(statement = "cc-by-nc-4.0", extra = """, "Artist":{"value":"Crafted"}""")
    assertEquals(nc.rights.map(_.licence.plain), Right("CC-BY-NC-4.0"))
    assertEquals(kit.licences.readName(Licence("CC-BY-NC-4.0")).family.plain, "cc-by-nc")

  test("boolean Commons metadata still enforces non-free and explicit attribution restrictions"):
    val base =
      """{"url":"https://upload.wikimedia.org/a.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:A.jpg","extmetadata":{"License":{"value":"cc0"},"FLAG":{"value":true}}}"""
    Vector("NonFree", "AttributionRequired").foreach { field =>
      val item = Commons
        .record(Json.parse(base.replace("FLAG", field)).toOption.get, MediaItem.Key("File:A.jpg"), kit.licences)
        .toOption
        .get
      assert(item.withheld.isDefined)
    }
