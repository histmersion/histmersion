package com.histmersion
package domain.catalogue.events

import domain.kernel.time.Year

import munit.FunSuite

final class NearbySuite extends FunSuite:
  private def settings(limit: Int): Event.Lead.Nearby.Settings = Event.Lead.Nearby.Settings(
    km = EventService.Tolerance.Km(300.0),
    largeVei = Event.CatalogueRef.Vei(5),
    largeMagnitude = Event.CatalogueRef.Magnitude(7.0),
    limit = EventService.Limit.lifted(limit)
  )

  private def lead(id: String)(label: String, near: Int, names: Vector[String] = Vector.empty): Event.Lead.Nearby =
    Event.Lead.Nearby.of(
      Event.Lead.Nearby.Found(
        id = Event.Id.lifted(id),
        label = Event.Label.lifted(label),
        kind = Event.Kind("eruption"),
        names = names.map(Event.Names.lifted),
        timeSpan = Event.TimeSpan(notBefore = Some(Year(-1624L)), notAfter = Some(Year(-1596L))),
        vei = Some(Event.CatalogueRef.Vei(7)),
        magnitude = None,
        near = Event.Lead.FindingsNear.counted(near),
        provider = Event.Catalogue("gvp")
      ),
      Vector.empty
    )

  private def ids(found: Vector[Event.Lead.Nearby]): Vector[String] = found.map(lead => Event.Id.rawOf(lead.eventId))

  private val found: Vector[Event.Lead.Nearby] = Vector(
    lead("zz_b")("Bravo eruption", near = 3),
    lead("zz_a")("Alpha eruption", near = 3),
    lead("zz_c")("Charlie eruption", near = 9, names = Vector("Thera")),
    lead("zz_d")("Delta eruption", near = 1)
  )

  test("leads rank by findings near, then id, and stop at the limit"):
    val none = Event.Lead.Nearby.Text("Nothing named.")
    assertEquals(ids(Event.Lead.Nearby.chosen(found, none, settings(limit = 2))), Vector("zz_c", "zz_a"))
    assertEquals(
      ids(Event.Lead.Nearby.chosen(found.reverse, none, settings(limit = 10))),
      Vector("zz_c", "zz_a", "zz_b", "zz_d")
    )
    assertEquals(Event.Lead.Nearby.chosen(found, none, settings(limit = 0)), Vector.empty)

  test("an event the text names by label or by another name of four letters or more is left out, ignoring case"):
    assertEquals(
      ids(Event.Lead.Nearby.chosen(found, Event.Lead.Nearby.Text("Of THERA and the alpha ERUPTION."), settings(10))),
      Vector("zz_b", "zz_d")
    )
    val short = Vector(lead("zz_e")("Eruption", near = 2, names = Vector("Ash")))
    assertEquals(ids(Event.Lead.Nearby.chosen(short, Event.Lead.Nearby.Text("ash fell"), settings(10))), Vector("zz_e"))

  test("only the first three times the limit are considered before named events are dropped"):
    val many = (1 to 6).toVector.map(n => lead(s"zz_$n")(s"Named$n event", near = 10 - n))
    val text = Event.Lead.Nearby.Text("named1 event named2 event named3 event")
    assertEquals(ids(Event.Lead.Nearby.chosen(many, text, settings(limit = 1))), Vector.empty)
    assertEquals(ids(Event.Lead.Nearby.chosen(many, text, settings(limit = 2))), Vector("zz_4", "zz_5"))
