package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.events.{Event, EventExchange}
import domain.catalogue.evidence.Attestation
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.places.{Place, PlaceExchange}
import domain.catalogue.stored.exchange.GeometryHex
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.time.Year
import util.data.exchange.{Bundle, Carried}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class CatalogueDecisionSuite extends FunSuite:
  private val mark = Carried.Mark(
    Id.of[Record](UUID.fromString("00000000-0000-7000-8000-000000000001")),
    Id.of[Origin](UUID.fromString("00000000-0000-7000-8000-000000000002")),
    Bundle.Time.now(Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC)),
    Creator.unrecorded
  )

  private val place = PlaceExchange.Recorded(
    Place(Place.Id("home"), Place.Label("A hill")),
    None,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    mark
  )

  private val event = EventExchange.Recorded(
    Event(
      Event.Id("home"),
      Event.Label("The great quake"),
      Event.Kind("earthquake"),
      Event.TimeSpan(notBefore = Some(Year(-1205L)), beginBy = None, endFrom = None, notAfter = Some(Year(-1195L))),
      Event.Historicity.Attested,
      Some(Place.Id("hill")),
      None,
      None,
      None,
      Event.Scale.Local,
      Event.ScaleStated.Inferred,
      Event.Tier.Attested,
      Event.Precision.Precise,
      None,
      None,
      None,
      Vector.empty,
      None,
      None,
      None,
      None,
      None
    ),
    mark,
    None,
    Vector.empty,
    Vector.empty,
    Vector.empty
  )

  test("place equivalence distinguishes a null period from an open range"):
    assertEquals(
      place.equivalent(place.modify(_.place.label).setTo(Place.Label("Renamed")), GeometryHex),
      Right(PlaceExchange.Match.Same)
    )
    assertEquals(
      place.equivalent(place.modify(_.period).setTo(Some(Place.Period(start = None, end = None))), GeometryHex),
      Right(PlaceExchange.Match.Different)
    )

  test("place matching gates normalized labels and kinds on spatial evidence"):
    val local = place.modify(_.place.label).setTo(Place.Label("The hill"))
    val other = place.modify(_.place.label).setTo(Place.Label("Hill, the"))
    assertEquals(
      local.matches(other, PlaceExchange.Match.Same),
      PlaceExchange.Match.Same
    )
    assertEquals(local.matches(other, PlaceExchange.Match.Different), PlaceExchange.Match.Different)
    assertEquals(
      local.matches(other.modify(_.place.kind).setTo(Place.Kind("site")), PlaceExchange.Match.Same),
      PlaceExchange.Match.Different
    )
    assertEquals(
      place.equivalent(
        place.modify(_.place.geometry).setTo(Some(Place.Geometry("""{"type":"Point","coordinates":[1,2]}"""))),
        GeometryHex
      ),
      Right(PlaceExchange.Match.Different)
    )

  test("place folds preserve the winner and union keyed children in code-point order"):
    def name(id: Place.Id, text: String): Place.Name = Place.Name(
      id,
      Place.Name.Value.lifted(text),
      None,
      Place.Period(start = None, end = None),
      Place.Name.Manual(literal = false),
      Place.Name.ImportSource(""),
      Place.Name.ImportRef(""),
      None,
      None
    )
    val left = place.modify(_.names).setTo(Vector(name(Place.Id("home"), "𐐀")))
    val right = place
      .modify(_.place.id)
      .setTo(Place.Id("away"))
      .modify(_.place.source)
      .setTo(Some(Place.Source("survey")))
      .modify(_.names)
      .setTo(Vector(name(Place.Id("away"), "\uE000"), name(Place.Id("away"), "𐐀")))
    val folded = left.folded(right)
    assertEquals(folded.mark, left.mark)
    assertEquals(folded.place.id, left.place.id)
    assertEquals(folded.place.source, right.place.source)
    assertEquals(folded.names.map(_.name), Vector(Place.Name.Value("\uE000"), Place.Name.Value("𐐀")))
    assert(folded.names.forall(_.placeId == left.place.id))
    assertEquals(folded.folded(right), folded)
    val offered = right
      .modify(_.place.geometry)
      .setTo(Some(Place.Geometry("incoming")))
      .modify(_.mark.uid)
      .setTo(Id.of[Record](UUID.fromString("00000000-0000-7000-8000-000000000003")))
    val chosen = left.chosen(offered, PlaceExchange.Choice.Incoming)
    assertEquals(chosen.mark, left.mark)
    assertEquals(chosen.place.id, left.place.id)
    assertEquals(chosen.place.geometry, offered.place.geometry)
    assertEquals(left.chosen(offered, PlaceExchange.Choice.Local), left)

  test("event matching uses fingerprint, overlapping outer bounds and the same place"):
    val renamed = event
      .modify(_.event.id)
      .setTo(Event.Id("away"))
      .modify(_.event.label)
      .setTo(Event.Label("Great quake, the"))
      .modify(_.event.timeSpan.notBefore)
      .setTo(Some(Year(-1200L)))
    assertEquals(event.matches(renamed, GeometryHex), Right(EventExchange.Match.Same))
    assertEquals(event.equivalent(renamed, GeometryHex), Right(EventExchange.Match.Different))
    assertEquals(
      event.matches(renamed.modify(_.event.placeId).setTo(Some(Place.Id("other"))), GeometryHex),
      Right(EventExchange.Match.Different)
    )
    assertEquals(
      event.matches(renamed.modify(_.event.timeSpan.notBefore).setTo(Some(Year(-1190L))), GeometryHex),
      Right(EventExchange.Match.Different)
    )
    assertEquals(
      event.modify(_.event.label).setTo(Event.Label("")).matches(event, GeometryHex),
      Right(EventExchange.Match.Different)
    )

  test("merge geometry identity uses EWKB across GeoJSON representations"):
    val first = """{"type":"Point","coordinates":[1,2]}"""
    val second = """{ "coordinates": [1.0, 2.0], "type": "Point" }"""
    val local = place.modify(_.place.geometry).setTo(Some(Place.Geometry.lifted(first)))
    val offered = place.modify(_.place.geometry).setTo(Some(Place.Geometry.lifted(second)))
    assertEquals(local.equivalent(offered, GeometryHex), Right(PlaceExchange.Match.Same))
    val left =
      event.modify(_.event.placeId).setTo(None).modify(_.event.geometry).setTo(Some(Event.Geometry.lifted(first)))
    val right =
      event.modify(_.event.placeId).setTo(None).modify(_.event.geometry).setTo(Some(Event.Geometry.lifted(second)))
    assertEquals(left.equivalent(right, GeometryHex), Right(EventExchange.Match.Same))
    assertEquals(left.matches(right, GeometryHex), Right(EventExchange.Match.Same))
    assert(local.equivalent(offered.modify(_.place.geometry).setTo(Some(Place.Geometry("broken"))), GeometryHex).isLeft)

  test("event folds retain the winner's dating group and deduplicate participants"):
    val actor =
      Event.Participant(event.event.id, Event.Participant.Actor("fleet"), Event.Participant.Role("ally"), None)
    val left = event
      .modify(_.event.central)
      .setTo(Some(Event.Central(-1200L)))
      .modify(_.participants)
      .setTo(Vector(actor))
    val right = event
      .modify(_.event.id)
      .setTo(Event.Id("away"))
      .modify(_.event.plusMinus)
      .setTo(Some(Event.PlusMinus(10L)))
      .modify(_.event.description)
      .setTo(Some(Event.Description("evidence")))
      .modify(_.participants)
      .setTo(Vector(actor.modify(_.eventId).setTo(Event.Id("away"))))
    val folded = left.folded(right)
    assertEquals(folded.event.central, left.event.central)
    assertEquals(folded.event.plusMinus, None)
    assertEquals(folded.event.description, right.event.description)
    assertEquals(folded.participants, Vector(actor))
    assertEquals(folded.mark, left.mark)
    assertEquals(folded.folded(right), folded)
    assertEquals(event.folded(right).event.plusMinus, right.event.plusMinus)
    val offered = right.modify(_.mark.uid).setTo(Id.of[Record](UUID.fromString("00000000-0000-7000-8000-000000000003")))
    val chosen = left.chosen(offered, EventExchange.Choice.Incoming)
    assertEquals(chosen.mark, left.mark)
    assertEquals(chosen.event.id, left.event.id)
    assertEquals(chosen.event.plusMinus, right.event.plusMinus)
    assertEquals(left.chosen(offered, EventExchange.Choice.Local), left)

  test("attestation decisions keep quote identity and clear only positional anchors"):
    val attestation = Attestation(
      Attestation.Id(1L),
      Event.Citekey("source"),
      Attestation.TargetType.Place,
      Attestation.TargetId("hill"),
      quote = Some(Attestation.Quote("the gate")),
      charStart = Some(Attestation.CharStart(99)),
      charEnd = Some(Attestation.CharEnd(107)),
      chunkOrd = Some(Attestation.ChunkOrd(2)),
      page = Some(Attestation.PageLabel("12"))
    )
    assertEquals(attestation.anchor, Attestation.Anchor.Positional)
    val found = attestation.reanchored(Passage.Text("Beyond the gate lies the road")).get
    assertEquals(attestation.equivalent(found), Attestation.Match.Same)
    assertEquals(found.charStart, Some(Attestation.CharStart(7)))
    assertEquals(found.charEnd, Some(Attestation.CharEnd(15)))
    assertEquals(attestation.unanchored.charStart, None)
    assertEquals(attestation.unanchored.page, attestation.page)
    assertEquals(attestation.unanchored.quote, attestation.quote)
    assertEquals(attestation.modify(_.quote).setTo(None).unanchored.anchor, Attestation.Anchor.Unpositioned)
