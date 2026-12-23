package com.histmersion
package plugins.media

import plugin.api.{GazetteerRef, Json, MediaEvent, MediaPlace, Plugin, Registry, WikidataId}
import util.plugins.PluginSet

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.util.ServiceLoader

import scala.io.Source
import scala.jdk.CollectionConverters.*

final class MediaPluginsKitSuite extends FunSuite:
  private val kit = MediaKit(getClass.getClassLoader)
  private val ids: Vector[String] = Vector(
    "wikidata",
    "depicts",
    "met",
    "cleveland",
    "aic",
    "loc",
    "pleiades",
    "opencontext",
    "smithsonian",
    "europeana"
  )
  private val place = MediaPlace(
    MediaPlace.Id("fixture"),
    MediaPlace.Label("Mycenae"),
    Some(WikidataId("Q132564")),
    ids = Vector(GazetteerRef.Scheme("pleiades") -> GazetteerRef.Id("570491"))
  )
  private val event = MediaEvent(MediaEvent.Id("event"), MediaEvent.Label("Event"), Some(WikidataId("Q203729")))

  ids.foreach { id =>
    test(s"$id loads its approved ServiceLoader entry and registers without HTTP"):
      assertEquals(
        kit.run(id = id) { harness =>
          assertEquals(harness.status, PluginSet.Status.Registered, harness.notes.toString)
          assert(harness.media(Registry.Id.of(id)).isRight)
          assertEquals(harness.requests, Vector.empty)
        },
        Right(())
      )

    test(s"$id refuses an ungranted API host before transport"):
      val path =
        if id == "opencontext" then "open-context" else if id == "depicts" || id == "wikidata" then "wikidata" else id
      val block = if Set("smithsonian", "europeana")(id) then
        "api-key = \"env:HISTMERSION_PLUGIN_SECRET_MEDIA_FIXTURE_KEY\""
      else ""
      assertEquals(
        kit.run(
          id = id,
          block = block,
          host =
            s"histmersion.media.$path.api-url = \"https://ungranted.example/api\"\nhistmersion.media.commons.api-url = \"https://ungranted.example/commons\""
        ) { harness =>
          if Set("wikidata", "depicts", "pleiades")(id) then
            val _ = harness.mediaTargets(Registry.Id.of(id), Vector(place), Vector(event))
          else
            val _ = harness.searchMedia(Registry.Id.of(id), place)
          assertEquals(harness.requests, Vector.empty)
        },
        Right(())
      )
  }

  test("exactly ten media services are discoverable and their native constructors are reachable"):
    val found = ServiceLoader
      .load(classOf[Plugin], getClass.getClassLoader)
      .iterator
      .asScala
      .toVector
      .filter(_.info.id.plain.startsWith("media-"))
    assertEquals(found.map(_.info.id.plain).sorted, ids.map("media-" + _).sorted)
    val source =
      Source.fromResource("META-INF/native-image/com.histmersion/plugins-media/reachability-metadata.json")
    val metadata = try source.mkString
    finally source.close()
    val reflection =
      MediaRecord(Json.parse(metadata).fold(failure => fail(failure.toString), identity)).rows("reflection")
    found.foreach(plugin =>
      val entry =
        reflection.find(_.text("type").contains(plugin.getClass.getName)).getOrElse(fail("missing native metadata"))
      assert(
        entry
          .rows("methods")
          .exists(method => method.text("name").contains("<init>") && method.array("parameterTypes").exists(_.isEmpty))
      )
    )

  test("defaults enable eight keyless plugins and disable the two optional free-key plugins"):
    ids.foreach { id =>
      val conf = ConfigFactory.parseResources(s"META-INF/histmersion/plugins/media-$id.conf").resolve()
      assertEquals(conf.getBoolean("enabled"), !Set("smithsonian", "europeana")(id))
      if Set("smithsonian", "europeana")(id) then assert(conf.getIsNull("api-key"))
    }

  Vector("smithsonian", "europeana").foreach { id =>
    test(s"$id never sends a key to an image host selected as the API endpoint"):
      assertEquals(
        kit.run(
          id = id,
          block = "api-key = \"env:HISTMERSION_PLUGIN_SECRET_MEDIA_FIXTURE_KEY\"",
          host = s"histmersion.media.$id.api-url = \"https://ids.si.edu/api\""
        ) { harness =>
          assert(harness.searchMedia(Registry.Id.of(id), place).isLeft)
          assertEquals(harness.requests, Vector.empty)
        },
        Right(())
      )

    test(s"$id missing key explains refusal without HTTP"):
      assertEquals(
        kit.run(id = id) { harness =>
          assert(harness.searchMedia(Registry.Id.of(id), place).isLeft)
          assertEquals(harness.requests, Vector.empty)
        },
        Right(())
      )

    test(s"$id failed secret resolution withdraws its collection"):
      assertEquals(
        kit.run(id = id, block = "api-key = \"env:HISTMERSION_PLUGIN_SECRET_ABSENT_MEDIA_FIXTURE_KEY\"") { harness =>
          assert(harness.status != PluginSet.Status.Registered)
          assert(harness.media(Registry.Id.of(id)).isLeft)
          assertEquals(harness.requests, Vector.empty)
        },
        Right(())
      )
  }

  test("per-collection switches and the host switch refuse imports without requests"):
    Vector("met", "cleveland", "aic", "loc", "pleiades", "opencontext", "smithsonian", "europeana").foreach { id =>
      val path = if id == "opencontext" then "open-context" else id
      assertEquals(
        kit.run(id = id, host = s"histmersion.media.$path.enabled = false") { harness =>
          assert(harness.searchMedia(Registry.Id.of(id), place).isLeft)
          assertEquals(harness.requests, Vector.empty)
        },
        Right(())
      )
    }
    assertEquals(
      kit.run(id = "met", block = "enabled = false")(harness =>
        assertEquals(harness.status, PluginSet.Status.Disabled)
      ),
      Right(())
    )
