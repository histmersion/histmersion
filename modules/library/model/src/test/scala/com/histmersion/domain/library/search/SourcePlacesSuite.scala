package com.histmersion
package domain.library.search

import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.library.Citekey
import domain.library.findings.Finding
import kernel.Newtype
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Instant

final class SourcePlacesSuite extends FunSuite:
  private type Moment = Moment.T
  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): Moment = carry(Instant.parse(text))

  private type Word = Word.T
  private object Word extends Newtype[String, Pure]:
    def numbered(prefix: String, number: Int): Word = carry(s"$prefix$number")

  private def finding(id: Word, citekey: Citekey): Finding = Finding(
    id = Finding.Id.lift.carried(id),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:10:00Z"), Id.Random(high = 3L, low = 4L)),
    citekey = citekey,
    claim = Finding.Claim("A claim."),
    region = None,
    point = None,
    period = None,
    periodName = None,
    tags = Vector.empty,
    confidence = None,
    significance = None,
    creator = Creator.Unknown(job = None),
    created = None,
    updated = Finding.Time.lift.carried(Moment.at("2026-12-03T10:00:00Z")),
    origin = Id.v7[Origin](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 1L, low = 2L))
  )

  private def tell = Citekey("zq_tell1990")
  private def cove = Citekey("zq_cove2001")
  private def land = Place.Id("zq_land")
  private def port = Place.Id("zq_port")

  test("a source is at every place one of its findings is placed at, once, in citekey then place order"):
    val placed = Vector(
      Search.Placed(finding(Word("zq_tell1990#1"), tell), Vector(port, land)),
      Search.Placed(finding(Word("zq_cove2001#0"), cove), Vector(port)),
      Search.Placed(finding(Word("zq_tell1990#0"), tell), Vector(land)),
      Search.Placed(finding(Word("zq_cove2001#1"), cove), Vector.empty)
    )
    assertEquals(
      SourcePlaces.of(placed),
      Vector(
        SourcePlaces.Link(cove, port),
        SourcePlaces.Link(tell, land),
        SourcePlaces.Link(tell, port)
      )
    )

  test("the index lists each source's places in order and nothing for an unplaced source"):
    val index = SourcePlaces.Index.of(
      Vector(SourcePlaces.Link(tell, port), SourcePlaces.Link(cove, port), SourcePlaces.Link(tell, land))
    )
    assertEquals(index.placesOf(tell), Vector(land, port))
    assertEquals(index.placesOf(cove), Vector(port))
    assertEquals(index.placesOf(Citekey("zq_bare")), Vector.empty)
    assertEquals(index.places, Vector(land, port))
    assertEquals(SourcePlaces.Index.empty.placesOf(tell), Vector.empty)

  test("only a source unit over listed places, with no finding-level place criterion, is read from the index"):
    val placeless = Filter.everything
    val tagged = Filter.everything.modify(_.tags).setTo(Vector(Filter.Tag("zq")))
    assert(SourcePlaces.indexes(Histogram.Unit.Sources, placeless, Tree.Places.Listed))
    assert(SourcePlaces.indexes(Histogram.Unit.Starts, placeless, Tree.Places.Listed))
    assert(!SourcePlaces.indexes(Histogram.Unit.Findings, placeless, Tree.Places.Listed))
    assert(!SourcePlaces.indexes(Histogram.Unit.Sources, placeless, Tree.Places.Omitted))
    assert(!SourcePlaces.indexes(Histogram.Unit.Sources, tagged, Tree.Places.Listed))

  test("for any findings, the derived links are the specification and the index answers each source's places"):
    val citekeys = Gen.oneOf(tell, cove, Citekey("zq_bare"))
    val places = Gen.containerOf[Vector, Place.Id](Gen.oneOf(land, port, Place.Id("zq_sea")))
    val one = for
      number <- Gen.choose(0, 40)
      citekey <- citekeys
      at <- places
    yield Search.Placed(finding(Word.numbered("zq#", number), citekey), at)
    val property = Prop.forAll(Gen.containerOf[Vector, Search.Placed](one)) { placed =>
      val links = SourcePlaces.of(placed)
      val specified = placed.flatMap(found => found.places.map(SourcePlaces.Link(found.finding.citekey, _))).toSet
      val index = SourcePlaces.Index.of(links)
      links.toSet == specified && links == links.distinct.sorted &&
      SourcePlaces.of(placed.reverse) == links &&
      placed
        .map(_.finding.citekey)
        .distinct
        .forall(citekey => index.placesOf(citekey) == links.filter(_.citekey == citekey).map(_.place))
    }
    val checked = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(checked.passed, checked.status.toString)
