package com.histmersion
package api.catalogue.events

import kernel.boundary.text.Show.shown

import munit.FunSuite

final class EventsMarkdownSuite extends FunSuite:
  private def event: Event.Summary = Event.Summary(
    id = Event.Id("sample"),
    label = Event.Label("Sample"),
    kind = Event.Kind("battle"),
    timeSpan = Event.TimeSpan(notBefore = None, beginBy = None, endFrom = None, notAfter = None),
    historicity = Event.Historicity("attested"),
    placeId = None,
    parentId = None,
    description = None,
    citekey = None,
    scale = Event.Scale("local"),
    scaleStated = Event.ScaleStated(literal = false),
    tier = Event.Tier("attested"),
    precision = Event.Precision("undated"),
    central = None,
    plusMinus = None,
    datingMethod = None
  )

  private def line: String = "- **Sample** `sample` _(battle · local · attested · undated)_"

  test("paged event Markdown retains continuation, full-set and last-page hints"):
    def page(total: Event.Page.Total, offset: Event.Page.Offset, next: Option[Event.Page.Offset]): Event.Page =
      Event.Page(
        total,
        Vector(event),
        offset,
        next
      )
    val first = page(total = Event.Page.Total(3), offset = Event.Page.Offset(0), next = Some(Event.Page.Offset(1)))
    assertEquals(
      first.markdownList(Some(Event.Page.FullSetMax(500))).shown,
      s"### 1 of 3 event(s)\n\n$line\n\n_showing 1–1 of 3 — next: offset=1 — full set: limit=3_"
    )
    assertEquals(
      first.markdownList(Some(Event.Page.FullSetMax(2))).shown,
      s"### 1 of 3 event(s)\n\n$line\n\n_showing 1–1 of 3 — next: offset=1_"
    )
    assertEquals(
      page(total = Event.Page.Total(3), offset = Event.Page.Offset(2), next = None)
        .markdownList(Some(Event.Page.FullSetMax(500)))
        .shown,
      s"### 1 of 3 event(s)\n\n$line\n\n_showing 3–3 of 3 — full set: limit=3_"
    )
    assertEquals(
      page(total = Event.Page.Total(1), offset = Event.Page.Offset(0), next = None).markdownList().shown,
      s"### 1 event(s)\n\n$line"
    )
    assert(
      page(total = Event.Page.Total(Int.MaxValue), offset = Event.Page.Offset(Int.MaxValue - 1), next = None)
        .markdownList()
        .shown
        .endsWith("_showing 2147483647–2147483647 of 2147483647_")
    )

  test("empty event pages distinguish no matches from an offset past the end"):
    assertEquals(
      Event.Page(Event.Page.Total(0), Vector.empty, Event.Page.Offset(0), None).markdownList().shown,
      "_No matching events._"
    )
    assertEquals(
      Event.Page(Event.Page.Total(3), Vector.empty, Event.Page.Offset(4), None).markdownList().shown,
      "_No matching events._\n\n_offset=4 is past the end: there are 3_"
    )
