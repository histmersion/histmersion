package com.histmersion.api.catalogue.periods

import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite

final class HistoricalPeriodMarkdownSuite extends FunSuite:
  private def bronzeAge: HistoricalPeriod =
    HistoricalPeriod(
      id = HistoricalPeriod.Id("p0ds9qjq7b2"),
      label = HistoricalPeriod.Label("Bronze Age"),
      authority = Some(HistoricalPeriod.Authority("periodo")),
      period = HistoricalPeriod.Span(Year(-3200L), Year(-1050L)),
      region = Some(HistoricalPeriod.Region("Greece")),
      parentId = Some(HistoricalPeriod.Id("p0ds9qj")),
      preset = Some(PresetRegion.Aegean)
    )

  test("list renders the table with the preset label and BCE years"):
    val rendered = HistoricalPeriod.markdownList(Vector(bronzeAge)).shown
    val expected =
      """### 1 period(s)
        |
        || id | label | years | region | part of | timeline preset |
        ||---|---|---|---|---|---|
        || `p0ds9qjq7b2` | Bronze Age | 3200 BCE–1050 BCE | Greece | `p0ds9qj` | Aegean |""".stripMargin
    assertEquals(rendered, expected)

  test("empty list renders the no-periods line"):
    assertEquals(HistoricalPeriod.markdownList(Vector.empty).shown, "_No periods._")

  test("detail renders the bullets and the children"):
    val child = HistoricalPeriod(
      id = HistoricalPeriod.Id("p0ds9qjq7b2a"),
      label = HistoricalPeriod.Label("Bronze Age"),
      authority = Some(HistoricalPeriod.Authority("periodo")),
      period = HistoricalPeriod.Span(Year(-3200L), Year(-1050L)),
      region = Some(HistoricalPeriod.Region("Greece")),
      parentId = Some(HistoricalPeriod.Id("p0ds9qjq7b2")),
      preset = Some(PresetRegion.Aegean)
    )
    val parent = HistoricalPeriod(
      id = HistoricalPeriod.Id("p0ds9qj"),
      label = HistoricalPeriod.Label("Bronze Age"),
      authority = Some(HistoricalPeriod.Authority("periodo")),
      period = HistoricalPeriod.Span(Year(-3200L), Year(-1050L)),
      region = None,
      parentId = None,
      preset = Some(PresetRegion.Aegean)
    )
    val rendered = HistoricalPeriod.Detail(bronzeAge, Some(parent), Vector(child)).markdown.shown
    val expected =
      """### Bronze Age `p0ds9qjq7b2`
        |
        |- **years:** 3200 BCE–1050 BCE (signed: `-3200` to `-1050`, BCE negative)
        |- **region:** Greece
        |- **authority:** periodo
        |- **part of:** Bronze Age `p0ds9qj` (3200 BCE–1050 BCE)
        |- **timeline preset:** under Aegean
        |
        |**Divided into:**
        |
        |- Bronze Age `p0ds9qjq7b2a` — 3200 BCE–1050 BCE · Greece""".stripMargin
    assertEquals(rendered, expected)

  test("import result renders the counts and the skipped definitions"):
    val result = HistoricalPeriod.ImportResult(
      periods = HistoricalPeriod.ImportResult.Periods(3),
      roots = HistoricalPeriod.ImportResult.Roots(1),
      presets = HistoricalPeriod.ImportResult.Presets(2),
      skipped = Vector(
        HistoricalPeriod.SkippedPeriod(
          id = HistoricalPeriod.Id("p1"),
          label = HistoricalPeriod.Label("No span"),
          reason = HistoricalPeriod.Skip.NoSpan,
          detail = HistoricalPeriod.SkipDetail("missing start and end")
        )
      ),
      skippedCount = HistoricalPeriod.ImportResult.SkippedCount(2),
      removed = HistoricalPeriod.ImportResult.Removed(0)
    )
    val rendered = result.markdown.shown
    val expected =
      """imported 3 periods, 1 of them authority node — 2 timeline presets in the store
        |
        |skipped 2 definitions (not imported):
        |- `p1` No span: missing start and end
        |- …and 1 more""".stripMargin
    assertEquals(rendered, expected)
    val clean = HistoricalPeriod.ImportResult(
      periods = HistoricalPeriod.ImportResult.Periods(1),
      roots = HistoricalPeriod.ImportResult.Roots(0),
      presets = HistoricalPeriod.ImportResult.Presets(1),
      skipped = Vector.empty,
      skippedCount = HistoricalPeriod.ImportResult.SkippedCount(0),
      removed = HistoricalPeriod.ImportResult.Removed(0)
    )
    assert(
      clean.markdown.shown.startsWith("imported 1 period — 1 timeline preset"),
      clean.markdown.shown
    )
