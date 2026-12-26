package com.histmersion
package plugins.media

import plugin.api.{GazetteerRef, Json, MediaEvent, MediaPlace, Registry, Settings, WikidataId}
import plugin.testkit.HttpMode
import util.http.{Response, Status, Url}
import util.storage.Content

import munit.FunSuite

final class MediaTrafficSuite extends FunSuite:
  private val kit = MediaKit(getClass.getClassLoader)
  private val places: Vector[MediaPlace] = Vector(
    ("pleiades_570491", "Mycenae", Some("Q132564")),
    ("pleiades_697725", "Petra", Some("Q5788")),
    ("pleiades_757208100", "Zygouries", None),
    ("x_site", "X", Some("Q999")),
    ("geonames_146669", "Cyprus", Some("Q229")),
    ("geonames_163843", "Syria", None),
    ("geonames_248816", "Jordan", None),
    ("geonames_357994", "Egypt", None),
    ("geonames_390903", "Greece", Some("Q41"))
  ).map { (id, label, qid) =>
    MediaPlace(
      MediaPlace.Id.of(id),
      MediaPlace.Label.of(label),
      wikidata = qid.map(WikidataId.of),
      ids = if id.startsWith("pleiades_") then
        Vector(GazetteerRef.Scheme("pleiades") -> GazetteerRef.Id.of(id.stripPrefix("pleiades_")))
      else Vector.empty
    )
  }
  private val events: Vector[MediaEvent] = Vector(
    MediaEvent(MediaEvent.Id("battle_of_kadesh"), MediaEvent.Label("Battle of Kadesh"), Some(WikidataId("Q203729"))),
    MediaEvent(MediaEvent.Id("fall_of_x"), MediaEvent.Label("Fall of X"), Some(WikidataId("Q404")))
  )

  private def urls(id: String): Vector[String] = kit
    .text("traffic.txt")
    .linesIterator
    .dropWhile(_ != s"## $id (dry run)")
    .drop(1)
    .takeWhile(!_.startsWith("## "))
    .filter(_.startsWith("GET "))
    .map(_.stripPrefix("GET "))
    .toVector

  private def answer(url: String): Response =
    def json(name: String): Response = kit.response(name)
    if url.contains("ids=Q5002") then json("work-images")
    else if url.endsWith("ids=Q203729%7CQ404") then json("wd-depicted-by")
    else if url.contains("action=wbgetentities") then json("wbgetentities")
    else if url.contains("list=search") then json("commons-depicts")
    else if url.contains("prop=imageinfo") then json("imageinfo")
    else if url.contains("pleiades.stoa.org") then json("pleiades-place")
    else if url.contains("/v1.1/search?") then json("met-search")
    else if url.contains("collectionapi.metmuseum.org") then
      val id = url.split("/").last
      if Set("252448", "248284", "252447")(id) then
        val original = kit.text("met-object.json").replace("252448", id)
        val body = if id == "248284" then original.replace("\"isPublicDomain\": true", "\"isPublicDomain\": false")
        else if id == "252447" then original.replace("\"excavation\": \"Mycenae\"", "\"excavation\": \"Argos\"")
        else original
        Response(Status(200), Vector.empty, Content.utf8(body))
      else Response(Status(404), Vector.empty, Content.utf8(""))
    else if url.contains("clevelandart.org") then json("cma-search")
    else if url.contains("api.artic.edu") then json("aic-search")
    else if url.contains("www.loc.gov/item/") then json("loc-item")
    else if url.contains("www.loc.gov") then json("loc-search")
    else if url.contains("opencontext.org/media/") then json("oc-media")
    else if url.contains("opencontext.org/query/") then json("oc-search")
    else if url.contains("api.si.edu") then json("si-search")
    else if url.contains("/record/v2/search.json") then json("eu-search")
    else json("eu-record")

  Vector("wikidata", "depicts", "met", "cleveland", "aic", "loc", "pleiades", "opencontext", "smithsonian", "europeana")
    .foreach { id =>
      test(s"$id reproduces master's dry-run API request trace through the guarded testkit"):
        val expected = urls(id)
        assert(expected.nonEmpty)
        val mode = HttpMode.Stub(expected.map(url => Url.lift.carried(Settings.Text.of(url)) -> answer(url)).toMap)
        val block = if Set("smithsonian", "europeana")(id) then
          "api-key = \"env:HISTMERSION_PLUGIN_SECRET_MEDIA_FIXTURE_KEY\""
        else ""
        assertEquals(
          kit.run(id = id, mode, block = block) { harness =>
            val providers = Json
              .parse(kit.text("traffic.txt").linesIterator.next().stripPrefix("providers: "))
              .toOption
              .get
              .asArray
              .get
            val expectedDescription =
              providers.map(MediaRecord(_)).find(_.text("name").contains(id)).flatMap(_.text("description")).get
            assertEquals(
              harness.media(Registry.Id.of(id)).flatMap(_.describe).map(_.description.plain),
              Right(expectedDescription)
            )
            val found = harness.mediaTargets(
              Registry.Id.of(id),
              places,
              if id == "wikidata" || id == "depicts" then events else Vector.empty
            )
            assert(found.isRight, found.toString)
            assertEquals(harness.requests.map(_.url.toString), expected)
            assert(harness.requests.forall(!_.url.toString.contains("fixture-media-key")))
          },
          Right(())
        )
    }

  test("partial Own searches retain unanswered targets without publishing partial uses"):
    val expected = urls("depicts")
    val mode = HttpMode.Stub(expected.drop(1).map(url => Url.lift.carried(Settings.Text.of(url)) -> answer(url)).toMap)
    assertEquals(
      kit.run(id = "depicts", mode = mode) { harness =>
        val found = harness.mediaTargets(Registry.Id("depicts"), Vector.empty, events).toOption.get
        assertEquals(found.uses.size, 0)
        assertEquals(found.unanswered.size, 2)
        assert(found.failed.nonEmpty)
      },
      Right(())
    )
