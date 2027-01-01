package com.histmersion
package web.explore

import munit.FunSuite

final class LayerChoiceSuite extends FunSuite:
  private def words(field: PointLayers.Field, offered: Vector[PointLayers.Word] = Vector.empty): Vector[String] =
    LayerChoice.all(field, offered).map(_.value)

  test("event kinds offer all, then each group's all and its kinds, as master's taxonomy"):
    val choices = LayerChoice.all(PointLayers.Field.EventKind, Vector.empty)
    assertEquals(choices.head.label, "all")
    assertEquals(choices.head.word, None)
    val labels = choices.map(_.label)
    assert(labels.indexOf("all natural") < labels.indexOf("eruption"), labels)
    assert(labels.indexOf("eruption") < labels.indexOf("all human"), labels)
    assert(labels.indexOf("all human") < labels.indexOf("battle"), labels)
    assertEquals(choices.find(_.label == "siege").flatMap(_.group), Some("human events"))
    assert(
      EventKind.values
        .filter(_ != EventKind.Other)
        .forall(kind => words(PointLayers.Field.EventKind).contains(kind.wire))
    )

  test("an unknown kind seen on the map is offered once, and a known alias not again"):
    val seen = Vector(PointLayers.Word("coronation"), PointLayers.Word("rebellion"), PointLayers.Word("coronation"))
    val offered = words(PointLayers.Field.EventKind, seen)
    assertEquals(offered.count(_ == "coronation"), 1)
    assert(!offered.contains("rebellion"), offered)

  test("the tiers say what they mean"):
    val tiers = LayerChoice.all(PointLayers.Field.EventTier, Vector.empty)
    assertEquals(tiers.map(_.label), Vector("all", "attested by a source", "catalogue only"))
    assert(tiers.forall(_.hint.exists(_.nonEmpty)), tiers)

  test("site types list every known type with its glyph, and keep an unknown one"):
    val sites = LayerChoice.all(PointLayers.Field.SiteType, Vector(PointLayers.Word("nymphaeum")))
    assertEquals(sites.find(_.value == "port").map(_.label), Some("port, harbour"))
    assert(sites.exists(_.value == "nymphaeum"), sites)

  test("providers and licences read as their titles, not their keys"):
    assertEquals(LayerChoice.provider(PointLayers.Word("met-museum")), "The Metropolitan Museum of Art")
    assertEquals(LayerChoice.provider(PointLayers.Word("someone-else")), "someone-else")
    assertEquals(LayerChoice.licence(PointLayers.Word("cc-by-sa-4.0")), "CC BY-SA 4.0")
    assertEquals(LayerChoice.licence(PointLayers.Word("CC BY 3.0 US")), "CC BY 3.0 US")
    assertEquals(LayerChoice.licence(PointLayers.Word("cc0")), "CC0 1.0")
    assertEquals(LayerChoice.licence(PointLayers.Word("pdm")), "Public Domain Mark 1.0")
    assertEquals(LayerChoice.licence(PointLayers.Word("CC BY weird words")), "CC BY weird words")
    val providers = LayerChoice.all(PointLayers.Field.Provider, Vector(PointLayers.Word("met-museum")))
    assertEquals(providers.map(_.label), Vector("all", "The Metropolitan Museum of Art"))

  test("the sources layer has no options, as on master; the others keep theirs"):
    assert(!PointPanel.optioned(PointLayers.Kind.Findings))
    assert(PointPanel.optioned(PointLayers.Kind.Sites))
    assert(PointPanel.optioned(PointLayers.Kind.Events))
    assert(PointPanel.optioned(PointLayers.Kind.Pictures))

  test("the chosen entry is the one of the word, else all"):
    val tiers = LayerChoice.all(PointLayers.Field.EventTier, Vector.empty)
    assertEquals(LayerChoice.chosen(tiers, Some(PointLayers.Tier.Catalogue.word)).map(_.label), Some("catalogue only"))
    assertEquals(LayerChoice.chosen(tiers, None).map(_.label), Some("all"))
