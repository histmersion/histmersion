package com.histmersion
package domain.library.stored

import domain.automation.agents.Checkpoint
import domain.kernel.entity.Id
import domain.library.Citekey
import domain.library.acquisition.{Candidate, Work}
import domain.library.workflows.AcquisitionSweep
import util.jobs.{Job, RunJobs}

import munit.FunSuite

import java.util.UUID

final class AcquisitionCheckpointsSuite extends FunSuite:
  private val codecs = AcquisitionCheckpoints.codecs
  private def offer: Checkpoint.Output = Checkpoint.Output(
    """{"title":"Synthetic goal","notes":null,"queries":["tin trade"],"candidates":[{"doi":"10.5555/zq.first","title":"Synthetic evidence","year":2000,"authors":["Synthetic One"],"venue":null,"isOa":true,"query":"tin trade","abstractText":"A bounded abstract."}],"skipped":{"already queued":2,"in the corpus or queued":3},"stored":{"10.5555/zq.first":17}}"""
  )

  test("private ingest progress retains the committed child job beside its accepted result"):
    val ingested = AcquisitionSweep.Ingested(
      Work.Doi("10.5555/zq.first"),
      AcquisitionSweep.Ingested.Source.Stored(Citekey("zqs_ingested"))
    )
    val job = Id.of[Job](UUID.fromString("00000000-0000-7000-8000-000000000001"))
    Vector(None, Some(job)).foreach { child =>
      val progress = AcquisitionSweep.Ingesting(AcquisitionSweep.Tried(Vector(ingested), Vector.empty), child)
      assertEquals(codecs.ingesting.read(codecs.ingesting.write(progress)), Right(progress))
    }
    assert(codecs.ingesting.read(Checkpoint.Output("""{"tried":null,"job":null}""")).isLeft)

  test("discovery retains the flat legacy candidate, count-map and stored DOI-map shapes"):
    val found = codecs.discovered.read(offer).fold(error => fail(error.toString), identity)
    assertEquals(found.offered.map(_.doi), Vector(Work.Doi("10.5555/zq.first")))
    assertEquals(found.offered.map(_.access), Vector(Candidate.OpenAccess.Open))
    assertEquals(found.offered.flatMap(_.summary), Vector(AcquisitionSweep.Text("A bounded abstract.")))
    assertEquals(found.stored, Vector(AcquisitionSweep.Stored(Work.Doi("10.5555/zq.first"), Candidate.Id(17L))))
    assertEquals(
      found.skipped.map(_.reason),
      Vector(AcquisitionSweep.LeftOut.AlreadyQueued, AcquisitionSweep.LeftOut.Known)
    )
    assertEquals(codecs.discovered.read(codecs.discovered.write(found)), Right(found))

  test("a master discovery that found nothing, with no stored DOI map, reads as an empty discovery"):
    val empty = codecs.discovered
      .read(Checkpoint.Output("""{"title":"Tin","notes":null,"queries":[],"candidates":[],"skipped":{}}"""))
      .fold(error => fail(error.toString), identity)
    assertEquals(empty.offered, Vector.empty)
    assertEquals(empty.stored, Vector.empty)

  test("accepted ranking warnings stay separate from the retained pick array, including an empty array"):
    val found = codecs.discovered.read(offer).fold(error => fail(error.toString), identity)
    val checked = AcquisitionSweep.Checked(
      found.offered.map(AcquisitionSweep.Picked(_, AcquisitionSweep.Text("Explains the cargo"))),
      Vector(AcquisitionSweep.Text("rank: dropped an unlisted DOI"))
    )
    val restored = codecs.ranked.read(codecs.ranked.write(checked)).fold(error => fail(error.toString), identity)
    assertEquals(restored.picks, checked.picks)
    assertEquals(restored.warnings, Vector.empty)
    assertEquals(codecs.ranked.warnings(checked), Vector(RunJobs.Warning("rank: dropped an unlisted DOI")))
    val empty = AcquisitionSweep.Checked(Vector.empty, checked.warnings)
    assertEquals(codecs.ranked.write(empty), Checkpoint.Output("[]"))
    assertEquals(
      codecs.ranked.read(Checkpoint.Output("[]")),
      Right(AcquisitionSweep.Checked(Vector.empty, Vector.empty))
    )

  test("ingested checkpoints distinguish real keys from the exact retained dry projection"):
    val applied = AcquisitionSweep.Ingested(
      Work.Doi("10.5555/zq.first"),
      AcquisitionSweep.Ingested.Source.Stored(Citekey("zqs_ingested"))
    )
    val projected = AcquisitionSweep.Ingested(Work.Doi("10.5555/zq.second"), AcquisitionSweep.Ingested.Source.Projected)
    val retained = Checkpoint.Output(
      """[{"doi":"10.5555/zq.first","citekey":"zqs_ingested"},{"doi":"10.5555/zq.second","citekey":"(dry run: not written)"}]"""
    )
    assertEquals(codecs.ingested.read(retained), Right(Vector(applied, projected)))
    assertEquals(
      codecs.ingested.read(codecs.ingested.write(Vector(applied, projected))),
      Right(Vector(applied, projected))
    )
    assert(
      codecs.ingested
        .read(Checkpoint.Output("""[{"doi":"10.5555/zq.first","citekey":"(another invalid key)"}]"""))
        .isLeft
    )

  test("backlog-aware ingestion preserves structured failure entries and legal-copy classification"):
    val output = Checkpoint.Output(
      """{"ingested":[],"failed":[{"doi":"10.5555/zq.first","why":{"group":"acquisition","case":"NoLegalCopy","text":"No legal copy was found.","data":{"doi":"10.5555/zq.first"}},"noCopy":true}]}"""
    )
    val tried = codecs.tried.read(output).fold(error => fail(error.toString), identity)
    assertEquals(tried.failed.map(_.failure), Vector(AcquisitionSweep.Failure.NoCopy))
    assertEquals(codecs.tried.read(codecs.tried.write(tried)), Right(tried))
    assertEquals(
      codecs.parked.read(Checkpoint.Output("""{"waiting":2,"known":1}""")),
      Right(AcquisitionSweep.Parked(waiting = AcquisitionSweep.Count(2), known = AcquisitionSweep.Count(1)))
    )

  test("malformed checkpoints and unknown exclusion labels refuse replay"):
    Vector(
      Checkpoint.Output("null"),
      Checkpoint.Output("[null]"),
      Checkpoint.Output("""[{"candidate":null,"why":"invalid"}]""")
    ).foreach(output => assert(codecs.ranked.read(output).isLeft))
    assert(
      codecs.discovered
        .read(
          Checkpoint.Output(
            """{"title":"Synthetic","notes":null,"queries":[],"candidates":[],"skipped":{"unknown":1},"stored":{}}"""
          )
        )
        .isLeft
    )
    assert(
      codecs.tried
        .read(Checkpoint.Output("""{"ingested":[],"failed":[{"doi":"10.5555/zq.first","why":null,"noCopy":true}]}"""))
        .isLeft
    )
