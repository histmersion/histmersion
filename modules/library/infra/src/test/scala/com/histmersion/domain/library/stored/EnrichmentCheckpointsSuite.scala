package com.histmersion
package domain.library.stored

import domain.automation.agents.Checkpoint
import domain.kernel.time.{Period, Year}
import domain.library.workflows.{EnrichmentCheck, EnrichSource}
import util.jobs.RunJobs

import munit.FunSuite

final class EnrichmentCheckpointsSuite extends FunSuite:
  private val codecs = EnrichmentCheckpoints.codecs

  test("accepted classification and findings restore the retained flat checkpoint shapes"):
    val classification = Checkpoint.Output(
      """{"period":{"start":-1600,"end":-1200},"periodName":null,"regions":["Anatolia"],"status":"current","statusEvidence":"widely cited","summary":"Tin reached the Aegean by sea.","tags":["tin_trade"],"topics":["trade"]}"""
    )
    val classified = codecs.classified.read(classification).fold(error => fail(error.toString), identity)
    assertEquals(classified.value.period, Period.from(start = Year(-1600L), end = Year(-1200L)).toOption)
    assertEquals(classified.warnings, Vector.empty)
    assertEquals(codecs.classified.read(codecs.classified.write(classified)), Right(classified))
    val findings = Checkpoint.Output(
      """{"findings":[{"claim":"The ship carried tin.","confidence":"high","start":-1320,"end":-1320,"periodName":null,"place":"Synthetic Harbour","placeKind":"site","quote":"The ship carried tin.","ratio":1.0,"tags":["shipwreck"]}],"proposed":1,"quoteFailed":0}"""
    )
    val verified = codecs.verified.read(findings).fold(error => fail(error.toString), identity)
    assertEquals(verified.value.findings.size, 1)
    assertEquals(verified.value.proposed, EnrichmentCheck.Count(1))
    assertEquals(codecs.verified.read(codecs.verified.write(verified)), Right(verified))
    val warned = EnrichmentCheck.Checked(verified.value, Vector(EnrichmentCheck.Text("check the named place")))
    assertEquals(codecs.verified.read(codecs.verified.write(warned)), Right(verified))
    assertEquals(codecs.verified.write(warned), codecs.verified.write(verified))
    assertEquals(codecs.verified.warnings(warned), Vector(RunJobs.Warning("check the named place")))
    val classifiedWarning = EnrichmentCheck.Checked(classified.value, Vector(EnrichmentCheck.Text("check the period")))
    assertEquals(codecs.classified.write(classifiedWarning), codecs.classified.write(classified))
    assertEquals(codecs.classified.warnings(classifiedWarning), Vector(RunJobs.Warning("check the period")))

  test("loaded, geocoded and upstream checkpoints retain booleans and flat finding coordinates"):
    val loaded = Checkpoint.Output(
      """{"authors":[],"citekey":"zqsource2000_evidence","doi":null,"existingClaims":[],"hasNotes":false,"hasPeriod":false,"hasSummary":false,"head":"Synthetic evidence.","period":null,"regions":[],"status":"unassessed","tags":[],"title":"Synthetic evidence","topics":[],"updatedAt":"2026-12-20T12:00:00Z","venue":null,"windows":[{"heading":null,"index":1,"text":"Synthetic evidence."}],"year":2000}"""
    )
    val source = codecs.loaded.read(loaded).fold(error => fail(error.toString), identity)
    assertEquals(source.hasSummary, EnrichSource.Filled.No)
    assertEquals(codecs.loaded.read(codecs.loaded.write(source)), Right(source))
    val geocoded = Checkpoint.Output(
      """{"choices":[],"findings":[{"claim":"A synthetic claim.","confidence":"high","lat":36.1,"lon":31.4,"periodStart":-1320,"periodEnd":-1320,"periodName":null,"region":"Synthetic Harbour","significance":null,"tags":[]}]}"""
    )
    val placed = codecs.geocoded.read(geocoded).fold(error => fail(error.toString), identity)
    assert(placed.findings.headOption.flatMap(_.point).nonEmpty)
    val reencoded = codecs.geocoded.read(codecs.geocoded.write(placed)).fold(error => fail(error.toString), identity)
    assertEquals(reencoded.findings.map(_.point), placed.findings.map(_.point))
    assertEquals(reencoded.findings.map(_.period), placed.findings.map(_.period))
    val upstream = EnrichSource.Upstreamed(
      EnrichSource.Ran.No,
      EnrichmentCheck.Text("the source has no DOI"),
      EnrichSource.Retracted.No
    )
    assertEquals(
      codecs.upstreamed.read(
        Checkpoint.Output("""{"ran":false,"summary":"the source has no DOI","retracted":false}""")
      ),
      Right(upstream)
    )
    assertEquals(codecs.upstreamed.read(codecs.upstreamed.write(upstream)), Right(upstream))

  test("malformed dates, enums and coordinates refuse replay instead of inventing accepted values"):
    assert(codecs.loaded.read(Checkpoint.Output("null")).isLeft)
    assert(
      codecs.classified
        .read(
          Checkpoint.Output(
            """{"summary":"Synthetic","topics":[],"regions":[],"tags":[],"status":"invented","statusEvidence":""}"""
          )
        )
        .isLeft
    )
    assert(
      codecs.verified
        .read(
          Checkpoint.Output(
            """{"findings":[{"claim":"Synthetic","quote":"Synthetic","ratio":1.0,"confidence":"certain","tags":[]}],"proposed":1,"quoteFailed":0}"""
          )
        )
        .isLeft
    )
    assert(
      codecs.geocoded
        .read(Checkpoint.Output("""{"choices":[],"findings":[{"claim":"Synthetic","lat":36.1,"tags":[]}]}"""))
        .isLeft
    )
    assert(
      codecs.classified
        .read(
          Checkpoint.Output(
            """{"summary":"Synthetic","topics":[],"regions":[],"tags":[],"status":"current","statusEvidence":"evidence","period":{"start":10,"end":-10}}"""
          )
        )
        .isLeft
    )
    assert(codecs.notes.read(Checkpoint.Output("{}")).isLeft)
