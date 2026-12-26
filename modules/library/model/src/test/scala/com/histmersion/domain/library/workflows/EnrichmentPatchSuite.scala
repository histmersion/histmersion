package com.histmersion
package domain.library.workflows

import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.sources.{Body, Patch, Source}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class EnrichmentPatchSuite extends FunSuite:
  private val period = Period.from(start = Year(-1600L), end = Year(-1200L)).getOrElse(fail("period"))
  private val loaded = EnrichSource.Loaded(
    Citekey("zqsource2000_evidence"),
    Source.Title("Synthetic evidence"),
    Vector.empty,
    Some(Year(2000L)),
    None,
    Source.Status.Unassessed,
    hasSummary = EnrichSource.Filled.No,
    hasNotes = EnrichSource.Filled.No,
    hasPeriod = EnrichSource.Filled.No,
    None,
    Vector(Source.Topic("trade")),
    Vector.empty,
    Vector.empty,
    Source.Time.of(Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)),
    Body.Text("Synthetic evidence."),
    Vector.empty,
    Vector(Source.Tag("old")),
    None
  )
  private val classified = EnrichmentCheck.Classified(
    Source.Summary("A checked summary."),
    Vector(Source.Topic("trade"), Source.Topic("bronze")),
    Vector(Source.Region("Anatolia")),
    Vector(Source.Tag("old"), Source.Tag("tin")),
    Some(period),
    None,
    Source.Status.Current,
    EnrichmentCheck.Text("The source supplies the evidence")
  )
  private val finding = Finding.Input(
    Finding.Claim("The ship carried tin."),
    None,
    None,
    Some(period),
    None,
    Vector.empty,
    Some(Finding.Confidence.High),
    None
  )

  test("one patch fills missing prose and period, merges vocabulary and adds only new tags and findings"):
    val plan = Enrichment.Patch.of(loaded, classified, Vector(finding), Source.Notes("Checked notes."))
    assertEquals(plan.patch.metadata.status, Some(Source.Status.Current))
    assertEquals(plan.patch.summary, Some(classified.summary))
    assertEquals(plan.patch.notes, Some(Source.Notes("Checked notes.")))
    assertEquals(plan.patch.topics, Some(Vector(Source.Topic("trade"), Source.Topic("bronze"))))
    assertEquals(plan.patch.tags.map(_.add), Some(Vector(Source.Tag("tin"))))
    assertEquals(plan.patch.findings.map(_.add.map(_.claim)), Some(Vector(finding.claim)))
    assertEquals(plan.patch.expected, Some(loaded.updatedAt))
    assertEquals(plan.checkpoint.statusProposal, None)
    assertEquals(plan.checkpoint.findingsAdded, EnrichmentCheck.Count(1))

  test("existing prose and dates are preserved and a substantive status change becomes a proposal"):
    val current = loaded
      .modify(_.status)
      .setTo(Source.Status.Foundational)
      .modify(_.hasSummary)
      .setTo(EnrichSource.Filled.Yes)
      .modify(_.hasNotes)
      .setTo(EnrichSource.Filled.Yes)
      .modify(_.hasPeriod)
      .setTo(EnrichSource.Filled.Yes)
    val answer = classified.modify(_.status).setTo(Source.Status.Contested)
    val plan = Enrichment.Patch.of(current, answer, Vector.empty, Source.Notes("Checked notes."))
    assertEquals(plan.patch.metadata.status, None)
    assertEquals(plan.patch.summary, None)
    assertEquals(plan.patch.notes, None)
    assertEquals(plan.patch.period, Patch.Edit.Kept)
    assertEquals(plan.patch.findings, None)
    assertEquals(
      plan.checkpoint.statusProposal,
      Some(EnrichmentCheck.Text("contested: The source supplies the evidence"))
    )
    assertEquals(plan.checkpoint.findingsAdded, EnrichmentCheck.Count(0))
