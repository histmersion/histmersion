package com.histmersion.api.library.acquisition

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite

final class DiscoveryMarkdownSuite extends FunSuite:
  private def mirror(error: Option[Discovered.Text], running: Assessed.Running): Assessed.Mirror =
    Assessed.Mirror(error, Discovered.Count(2), running, Discovered.Text("http://zq.test/rw.csv"))

  test("the mirror reads as master's: done, running, or failed with the rows it still holds"):
    assertEquals(
      DiscoveryMarkdown.of(DiscoveryOperations.Retractions, mirror(None, Assessed.Running(literal = false))).shown,
      "Retraction Watch mirror: **2** row(s) from http://zq.test/rw.csv."
    )
    assertEquals(
      DiscoveryMarkdown.of(DiscoveryOperations.Refresh, mirror(None, Assessed.Running(literal = true))).shown,
      "Retraction Watch refresh running in the background; the mirror holds **2** row(s) so far. " +
        "Ask again to see whether it has finished."
    )
    assertEquals(
      DiscoveryMarkdown
        .of(
          DiscoveryOperations.Retractions,
          mirror(Some(Discovered.Text("no answer")), Assessed.Running(literal = false))
        )
        .shown,
      "Retraction Watch refresh FAILED: no answer (the mirror still holds 2 row(s))."
    )

  test("empty answers say so, and an assessment that keeps a status says how to force it"):
    val nothing = Discovered(Discovered.Count(0), Discovered.Text("zq"), Vector.empty)
    assertEquals(DiscoveryMarkdown.of(DiscoveryOperations.Discover, nothing).shown, "_No works found for **zq**._")
    val kept = Assessed(
      applied = None,
      checkedAt = None,
      citedByCount = Some(Discovered.Count(40)),
      citekey = Some(Discovered.Citekey("zqa_cited")),
      crossrefUpdates = Vector.empty,
      doi = Some(Discovered.Doi("10.5555/zq.cited")),
      flagged = Assessed.Flagged(literal = false),
      influentialCitations = None,
      isRetracted = Discovered.Retracted(literal = false),
      kept = Some(Discovered.Text("foundational")),
      recommendation = Discovered.Text("KEEP — 40 citation(s), no amendment on record"),
      retractionWatch = Vector.empty,
      target = Discovered.Text("zqa_cited"),
      verdict = Assessed.Verdict.Current,
      year = None
    )
    assert(
      DiscoveryMarkdown
        .of(DiscoveryOperations.Assess, kept)
        .shown
        .endsWith(
          "_Kept **foundational** (set by hand) — pass `--force-status` (`forceStatus: true`) to overwrite it with this verdict._"
        )
    )
    assertEquals(readFromString[Assessed](writeToString(kept)), kept)
    assert(writeToString(kept).contains("\"verdict\":\"current\""))
