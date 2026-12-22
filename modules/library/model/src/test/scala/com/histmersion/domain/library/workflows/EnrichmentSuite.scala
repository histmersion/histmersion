package com.histmersion
package domain.library.workflows

import domain.library.sources.Body
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class EnrichmentSuite extends FunSuite:
  test("quote verification normalizes OCR typography and line breaks before matching"):
    val quote = Enrichment.Quote("The ship carried ten tons of copper and one ton of tin.")
    val body = Body.Text("## The ship\n\nThe ship carried ten tons of cop-\nper and one ton of tin.")
    assertEquals(
      Enrichment.Quote.matched(quote, body, Enrichment.Minimum(0.8)),
      Enrichment.Matched(Enrichment.Presence.Verbatim, Enrichment.Ratio(1.0))
    )
    assertEquals(
      Enrichment.Quote.normalized(Enrichment.Quote("Ægean ‘ﬁnds’\u00ad")),
      Enrichment.Quote("aegean 'finds'")
    )

  test("long quotes tolerate one-letter OCR slips while short and invented quotes fail"):
    val body = Body.Text("A Mycenacan vessel carried copper ingots across the sea.")
    assert(
      Enrichment.Quote
        .matched(
          Enrichment.Quote("A Mycenaean vessel carried copper ingots across the sea."),
          body,
          Enrichment.Minimum(0.8)
        )
        .presence != Enrichment.Presence.Missing
    )
    assertEquals(
      Enrichment.Quote.matched(Enrichment.Quote("tbe vessel"), body, Enrichment.Minimum(0.5)).presence,
      Enrichment.Presence.Missing
    )
    assertEquals(
      Enrichment.Quote
        .matched(
          Enrichment.Quote("Cornish tin was shipped east by Phoenician traders every summer."),
          body,
          Enrichment.Minimum(0.8)
        )
        .presence,
      Enrichment.Presence.Missing
    )
    assertEquals(
      Enrichment.Quote.matched(Enrichment.Quote(""), body, Enrichment.Minimum(0.0)).presence,
      Enrichment.Presence.Missing
    )

  test("windows keep paragraphs, heading context and evenly spaced samples"):
    val body = Words.windows
    val windows = Enrichment.Window.split(body, Enrichment.Window.Chars(500), Enrichment.Window.Count(2))
    assertEquals(windows.map(_.index), Vector(Enrichment.Window.Index(1), Enrichment.Window.Index(2)))
    assertEquals(
      windows.map(_.heading),
      Vector(Some(Enrichment.Window.Heading("First")), Some(Enrichment.Window.Heading("Last")))
    )
    assertEquals(
      Enrichment.Window.split(Body.Text("  "), Enrichment.Window.Chars(0), Enrichment.Window.Count(0)),
      Vector.empty
    )
    assertEquals(Enrichment.Window.split(body, Enrichment.Window.Chars(500), Enrichment.Window.Count(1)).size, 1)

  private object Words extends Newtype[String, Pure]:
    def windows: Body.Text = Body.Text.lift.carried(
      carry(
        "# First\n\n" + "a" * 490 + "\n\n## Middle\n\n" + "b" * 490 + "\n\n## Last\n\n" + "c" * 490
      )
    )
