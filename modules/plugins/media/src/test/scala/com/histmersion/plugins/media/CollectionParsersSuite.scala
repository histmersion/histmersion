package com.histmersion
package plugins.media

import plugin.api.{Json, MediaRights, Plugin}

import munit.FunSuite

final class CollectionParsersSuite extends FunSuite:
  private val kit = MediaKit(getClass.getClassLoader)
  private def parsed(text: String): Json = Json.parse(text).toOption.get

  test("open-access refusals retain the stated flag or missing field in the original wording"):
    assertEquals(
      MediaRecord.notOpen("isPublicDomain", Some("false")),
      Plugin.Failure.Refused(Plugin.Failure.Reason("not Open Access (isPublicDomain is false)"))
    )
    assertEquals(
      MediaRecord.notOpen("is_public_domain", None),
      Plugin.Failure.Refused(Plugin.Failure.Reason("not Open Access (is_public_domain is missing)"))
    )
    assertEquals(
      MediaRecord.notOpen("share_license_status", Some("Copyright")),
      Plugin.Failure.Refused(Plugin.Failure.Reason("not Open Access (share_license_status is Copyright)"))
    )

  test("Met trusts the object's public-domain flag and converts astronomical BCE years"):
    val item = MetCollection.record(kit.json("met-object"), kit.conf("met")).toOption.get
    assertEquals(item.key.plain, "252448")
    assertEquals(item.rights.map(_.licence.plain), Right("CC0-1.0"))
    assertEquals(item.period.map(p => p.start.plain -> p.end.plain), Some(-1400 -> -1201))
    assertEquals(
      item.geography.map((k, v) => k.plain -> v.plain),
      Vector("excavation" -> "Mycenae", "country" -> "Greece")
    )
    val refused = MetCollection
      .record(
        parsed(kit.text("met-object.json").replace("\"isPublicDomain\": true", "\"isPublicDomain\": false")),
        kit.conf("met")
      )
      .toOption
      .get
    assert(refused.rights.isLeft)
    assert(MetCollection.record(parsed("{}"), kit.conf("met")).isLeft)

  test("Cleveland preserves record order, accession keys, culture, print renditions and historical dates"):
    val records = MediaRecord(kit.json("cma-search"))
      .array("data")
      .get
      .map(j => ClevelandCollection.record(j, kit.conf("cleveland")).toOption.get)
    assertEquals(records.map(_.key.plain), Vector("1916.131", "1916.979", "1933.311", "1974.38"))
    assertEquals(records.head.period.map(_.start.plain), Some(-499))
    assert(records.head.originalUrl.exists(_.plain.endsWith("_print.jpg")))
    val changed = kit.text("cma-search.json").replace("\"CC0\"", "\"Copyright\"")
    assert(
      ClevelandCollection
        .record(MediaRecord(parsed(changed)).array("data").get.head, kit.conf("cleveland"))
        .toOption
        .get
        .rights
        .isLeft
    )

  test("AIC requires is_public_domain and selects cached IIIF widths"):
    val records = MediaRecord(kit.json("aic-search"))
      .array("data")
      .get
      .map(j => ArtInstituteCollection.record(j, kit.conf("aic")).toOption.get)
    assertEquals(records.map(_.rights.isRight), Vector(true, false, true, true))
    assert(records.head.imageUrl.exists(_.plain.contains("/full/843,/0/default.jpg")))
    assert(records.head.thumbUrl.exists(_.plain.contains("/full/330,/0/default.jpg")))
    assertEquals(records.head.period.map(p => p.start.plain -> p.end.plain), Some(-65 -> -64))

  test("LoC selects JPEG renditions, dates maps by their years and refuses undated or recent rights"):
    val item = LocCollection.record(kit.json("loc-item"), kit.conf("loc")).toOption.get
    assertEquals(item.key.plain, "2007627513")
    assertEquals(item.period.map(p => p.start.plain -> p.end.plain), Some(1880 -> 1880))
    assertEquals(item.rights.map(_.licence.plain), Right("public-domain"))
    assertEquals(
      item.rights.map(_.url.map(_.plain)),
      Right(Some("https://www.loc.gov/legal/understanding-copyright/"))
    )
    assertEquals(
      item.rights.map(_.credit.plain),
      Right("Plan of Mycenae, Steffen, Bernhard, Library of Congress, Geography and Map Division")
    )
    def rightsOf(date: String): Either[Plugin.Failure, MediaRights] =
      LocCollection
        .record(Json.parse(kit.text("loc-item.json").replace("\"1880\"", date)).toOption.get, kit.conf("loc"))
        .toOption
        .get
        .rights
    assertEquals(rightsOf("\"undated\""), Left(MediaRecord.refused("no date")))
    assertEquals(rightsOf("\"1880-1931\""), Left(MediaRecord.refused("made after 1928 (may be in copyright)")))
    assert(rightsOf("\"1902 [1928]\"").isRight)
    assert(item.imageUrl.exists(_.plain.endsWith("/1024.jpg")))
    assert(item.thumbUrl.exists(_.plain.endsWith("/1024.jpg")))
    assert(item.originalUrl.exists(_.plain.endsWith("/4000.jpg")))
    assertEquals(LocCollection.id("https://www.loc.gov/item/abc/?fo=json"), Some("abc"))

  test("numeric periods retain half dates, reorder ends and never invent year zero"):
    assertEquals(
      MediaRecord.period(first = Some(-1), last = Some(1)).map(p => p.start.plain -> p.end.plain),
      Some(-1 -> 1)
    )
    assertEquals(MediaRecord.period(first = None, last = Some(4)).map(_.start.plain), Some(4))
    assertEquals(MediaRecord.period(first = Some(4), last = Some(2)).map(_.start.plain), Some(2))
    assertEquals(MediaRecord.period(first = Some(0), last = None), None)
    assertEquals(MediaRecord.period(first = Some(Long.MaxValue), last = None), None)

  test("gazetteer URI identities preserve schemes across query, fragment, and sws spellings"):
    val urls = Vector(
      "https://pleiades.stoa.org/places/697725#x",
      "http://sws.geonames.org/256075/",
      "https://wikidata.org/entity/Q5788?x=1"
    )
    assertEquals(
      urls.flatMap(MediaRecord.gazetteer).map((s, i) => s.plain -> i.plain),
      Vector("pleiades" -> "697725", "geonames" -> "256075", "wikidata" -> "Q5788")
    )
    assertEquals(MediaRecord.gazetteer("https://pleiades.stoa.org.evil/places/697725"), None)
