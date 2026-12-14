package com.histmersion
package architecture

import munit.FunSuite

import scala.io.Source

final class MediaPluginLibrariesSuite extends FunSuite:
  test("media library allowances remain confined to their approved parts"):
    val source = Source.fromResource("histmersion/plugin-libraries.tsv")
    val rows = try
      source.getLines().toVector.map(_.split("\t").toVector).map {
        case Vector(part, configuration, library) => (part, configuration, library)
        case other                                => fail(s"malformed plugin library: ${other.mkString(",")}")
      }
    finally source.close()
    val json = Set("jsoniter-scala", "kindlings-jsoniter-json")
    val jsonPlugins =
      Set("plugins-fetchers", "plugins-events", "plugins-media", "plugins-gazetteers", "plugins-calibre")
    val parts = rows.map(_._1).toSet
    assert(parts.contains("plugins-media"))
    assert(parts.contains("upstreams-media"))
    parts.foreach { part =>
      val baseline = Set("sttp-client4") ++
        (if part.startsWith("upstreams-") || jsonPlugins.contains(part) then json else Set.empty[String])
      val approved = part match
        case "upstreams-media" => Set("kindlings-parser")
        case "plugins-media"   => Set("chimney")
        case _                 => Set.empty[String]
      val dependencies = rows.collect { case (`part`, "dependency", library) => library }.toSet
      val allowed = rows.collect { case (`part`, "allowed", library) => library }.toSet
      val provided = rows.collect { case (`part`, "provided", library) => library }.toSet
      assertEquals(dependencies, baseline ++ approved, part)
      assertEquals(allowed, baseline ++ approved ++ Set("scala", "iron"), part)
      assertEquals(provided, if part == "plugins-media" then Set("chimney-iron") else Set.empty[String], part)
    }
