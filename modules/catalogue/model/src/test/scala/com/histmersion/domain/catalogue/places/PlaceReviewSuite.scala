package com.histmersion
package domain.catalogue.places

import domain.kernel.time.Year

import munit.FunSuite

final class PlaceReviewSuite extends FunSuite:
  private def extant: Year = Year(2100L)

  private def evidence(
      label: String,
      kind: Place.Kind = Place.Kind("region"),
      types: Vector[String] = Vector.empty,
      start: Option[Year] = None,
      end: Option[Year] = None,
      items: Vector[PlaceReview.LinkedItem] = Vector.empty
  ): PlaceReview.Evidence =
    PlaceReview.Evidence(
      id = Place.Id("pleiades_1"),
      label = Place.Label.lifted(label),
      kind = kind,
      featureTypes = types.map(PlaceReview.FeatureType.lifted),
      timePeriods = Vector.empty,
      start = start,
      end = end,
      items = items
    )

  private def line(proposal: Option[PlaceReview.Proposal]): Option[String] =
    proposal.map(found => PlaceReview.Line.rawOf(found.detail))

  test("a withdrawn duplicate with one seed place of that name merges into it"):
    val proposal = PlaceReview.propose(
      evidence("Withdrawn (duplicate): Zxtown"),
      Vector(PlaceReview.Candidate(Place.Id("pleiades_2"), Place.Label("Zxtown"), Place.Kind("site"))),
      extant
    )
    assertEquals(
      line(proposal),
      Some(
        "Withdrawn (duplicate): Zxtown: merge into pleiades_2 Zxtown — withdrawn by Pleiades as a duplicate of 'Zxtown'"
      )
    )
    assert(proposal.exists(_.fixable))

  test("a withdrawn duplicate with none or several candidates is listed for review"):
    assertEquals(
      line(PlaceReview.propose(evidence("Withdrawn duplicate: Zxtown"), Vector.empty, extant)),
      Some(
        "Withdrawn duplicate: Zxtown: review — withdrawn by Pleiades as a duplicate of 'Zxtown'; no seed place has that name"
      )
    )
    val several = Vector("pleiades_2", "pleiades_3").map(id =>
      PlaceReview.Candidate(Place.Id.lifted(id), Place.Label("Zxtown"), Place.Kind("site"))
    )
    val review = PlaceReview.propose(evidence("Withdrawn (duplicate): Zxtown"), several, extant)
    assert(line(review).exists(_.contains("2 seed places have that name (pleiades_2, pleiades_3)")))
    assert(review.exists(!_.fixable))

  test("another withdrawn title is reviewed; a feature is left alone"):
    assertEquals(
      line(PlaceReview.propose(evidence("Withdrawn"), Vector.empty, extant)),
      Some("Withdrawn: review — withdrawn by Pleiades, with no replacement named")
    )
    assertEquals(PlaceReview.propose(evidence("Zxriver", kind = Place.Kind("feature")), Vector.empty, extant), None)

  test("an administrative type makes a polity, with its own stated period unless still extant"):
    val dated = PlaceReview.propose(
      evidence("Zxprovince", types = Vector("province"), start = Some(Year(-100L)), end = Some(Year(300L))),
      Vector.empty,
      extant
    )
    assertEquals(
      line(dated),
      Some(
        "Zxprovince: region → polity — an administrative unit (a polity) [Pleiades types: province]"
      )
    )
    val extantOnly = PlaceReview.propose(
      evidence("Zxprovince", types = Vector("province"), start = Some(Year(-100L)), end = Some(Year(2100L))),
      Vector.empty,
      extant
    )
    assert(line(extantOnly).exists(_.contains("no source states its period — add one by hand")))

  test("a polity takes the linked item's period, said so"):
    val item = PlaceReview.LinkedItem(
      PlaceReview.LinkedItem.Ref("wikidata:Q1"),
      Some(PlaceReview.wikidataPolity),
      Some(Place.Period(start = Some(Year(-500L)), end = Some(Year(-300L))))
    )
    assertEquals(
      line(
        PlaceReview
          .propose(evidence("Zxsatrapy", types = Vector("satrapy"), items = Vector(item)), Vector.empty, extant)
      ),
      Some(
        "Zxsatrapy: region → polity, period 500 BCE–300 BCE — an administrative unit (a polity); the period from the " +
          "linked Wikidata item [Pleiades types: satrapy; wikidata:Q1: historical country 500 BCE–300 BCE]"
      )
    )

  test("a people type makes a people; a settlement a site unless its label says region"):
    assertEquals(
      line(PlaceReview.propose(evidence("Zxtribe", types = Vector("people")), Vector.empty, extant)),
      Some(
        "Zxtribe: region → people — a people or civic tribe — a group of persons, not a territory [Pleiades types: people]"
      )
    )
    assertEquals(
      line(PlaceReview.propose(evidence("Zxport", types = Vector("settlement", "deme-attic")), Vector.empty, extant)),
      Some(
        "Zxport: region → site — a settlement (deme-attic, settlement), not a region [Pleiades types: settlement, deme-attic]"
      )
    )
    assertEquals(
      PlaceReview.propose(evidence("Zxcoast (coastal region)", types = Vector("settlement")), Vector.empty, extant),
      None
    )

  test("a site that is also a settlement stays a site even with an administrative type"):
    assertEquals(
      PlaceReview
        .propose(
          evidence("Zxcapital", kind = Place.Kind("site"), types = Vector("settlement", "province")),
          Vector.empty,
          extant
        ),
      None
    )

  test("a linked historical country is evidence for a review, not a verdict"):
    val item = PlaceReview.LinkedItem(PlaceReview.LinkedItem.Ref("wikidata:Q2"), Some(PlaceReview.wikidataPolity), None)
    assert(
      line(PlaceReview.propose(evidence("Zxland", items = Vector(item)), Vector.empty, extant))
        .exists(_.contains("review — the linked Wikidata item is a historical country"))
    )

  test("a duplicate's name keys are the whole name's and each alternative's"):
    assertEquals(
      PlaceReview.duplicateKeys(Place.Label("Peiros/Piros (river)")).size,
      3
    )
    assertEquals(PlaceReview.duplicateOf(Place.Label("Zxtown")), None)
