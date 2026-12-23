package com.histmersion
package domain.catalogue.places

import munit.FunSuite

final class PlaceSearchStagesSuite extends FunSuite:
  private def id(raw: String): Place.Id = Place.Id.lifted(raw)

  private def name(raw: String): Place.Name.Value = Place.Name.Value.lifted(raw)

  private def staged(
      exact: Vector[Place.Id] = Vector.empty,
      keyed: Vector[Place.Id] = Vector.empty,
      curated: Vector[Place.Id] = Vector.empty,
      prefixed: Vector[(Place.Name.Value, Place.Id)] = Vector.empty,
      contained: Vector[Place.Id] = Vector.empty
  ): Place.Search.Staged = Place.Search.Staged(
    exact = exact,
    keyed = keyed,
    curated = curated,
    prefixed = prefixed,
    contained = contained
  )

  test("only ASCII letters are folded, as Postgres folds them under the C ctype"):
    assertEquals(Place.Search.folded("San Ūr ÉTÉ"), "san Ūr ÉtÉ")
    assertEquals(Place.Search.folded("Ур"), "Ур")

  test("the names starting with the words are cut to the stage's size in folded name, then id, order"):
    val chosen = staged(
      prefixed = Vector(name("Sanb") -> id("p3"), name("sana") -> id("p2"), name("SANA") -> id("p1"))
    ).chosen(Some(Place.Search.Limit(1)), Place.Search.Candidates(2))
    assertEquals(chosen, Set(id("p1"), id("p2")))

  test("the order of names and ids is by code point, as the C collation sorts"):
    val chosen = staged(
      prefixed = Vector(name("saﬁ") -> id("high"), name("sa𐐀") -> id("astral"))
    ).chosen(Some(Place.Search.Limit(1)), Place.Search.Candidates(1))
    assertEquals(chosen, Set(id("high")))

  test("the names containing the words are read only when the earlier stages give fewer places than asked"):
    val stages = staged(
      exact = Vector(id("e1")),
      keyed = Vector(id("k1")),
      curated = Vector(id("c1")),
      contained = Vector(id("z9"), id("a1"), id("a1"), id("m5"))
    )
    assertEquals(stages.chosen(Some(Place.Search.Limit(3)), Place.Search.Candidates(2)), Set("e1", "k1", "c1").map(id))
    assertEquals(
      stages.chosen(Some(Place.Search.Limit(4)), Place.Search.Candidates(2)),
      Set("e1", "k1", "c1", "a1", "m5").map(id)
    )
    assertEquals(stages.chosen(None, Place.Search.Candidates(9)), Set("e1", "k1", "c1", "a1", "m5", "z9").map(id))

  test("a stage's size below one reads one candidate"):
    val chosen = staged(prefixed = Vector(name("b") -> id("b"), name("a") -> id("a")))
      .chosen(Some(Place.Search.Limit(1)), Place.Search.Candidates(0))
    assertEquals(chosen, Set(id("a")))

  private def description(lang: Option[String], source: String, ref: String): Place.Description =
    Place.Description(
      placeId = id("p"),
      lang = lang.flatMap(Place.Name.Lang.stored),
      text = Place.Description.Text("text"),
      importSource = Place.Name.ImportSource.lifted(source),
      importRef = Place.Name.ImportRef.lifted(ref),
      importVersion = None
    )

  test("descriptions come English first, then by language with none last, source tier, reference and source"):
    val ordered = Vector(
      description(lang = Some("en"), source = "lpf:pleiades", ref = "b"),
      description(lang = Some("en"), source = "wikidata", ref = "a"),
      description(lang = Some("en"), source = "zzz", ref = "a"),
      description(lang = Some("en"), source = "yyy", ref = "b"),
      description(lang = Some("en"), source = "zzz", ref = "b"),
      description(lang = Some("de"), source = "lpf:x", ref = "a"),
      description(lang = Some("fr"), source = "lpf:x", ref = "a"),
      description(lang = None, source = "lpf:x", ref = "a")
    )
    assertEquals(ordered.reverse.sorted(using Place.Description.ordering), ordered)
    val interleaved = ordered.zipWithIndex.sortBy((_, index) => (index % 3, -index)).map(_._1)
    assertEquals(interleaved.sorted(using Place.Description.ordering), ordered)
