package com.histmersion
package server

import api.jobs.{InitPlan, JobDetail, JobInfo, JobsOperations}
import kernel.boundary.text.Show.shown
import util.jobs.Job

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Try

final class BasemapJobKindsOracleSuite extends FunSuite:
  private def empty: JobDetail = JobDetail(
    about = None,
    basemap = None,
    eventImport = None,
    eventRederive = None,
    events = None,
    init = None,
    mergeApply = None,
    media = None,
    planHash = None,
    recheck = None,
    skippedPeriodCount = JobDetail.SkippedCount(0),
    skippedPeriods = Vector.empty,
    vacuum = None
  )

  private def details: Vector[(String, JobDetail)] = Vector(
    "none" -> empty,
    "init" -> empty
      .modify(_.init)
      .setTo(
        Some(
          InitPlan(
            gazetteer = InitPlan.Gazetteer(literal = true),
            periodPresets = InitPlan.Presets(literal = true),
            fetch = Vector(InitPlan.Fetch("land")),
            check = InitPlan.Check(literal = false)
          )
        )
      ),
    "plan" -> empty.modify(_.planHash).setTo(Some(JobDetail.Raw("abc123"))),
    "vacuum" -> empty
      .modify(_.vacuum)
      .setTo(
        Some(
          JobDetail.Vacuum(
            JobDetail.Vacuum.Analyze(literal = true),
            Vector(JobDetail.Vacuum.Table("sources"), JobDetail.Vacuum.Table("places"))
          )
        )
      ),
    "media" -> empty.modify(_.media).setTo(Some(JobDetail.Raw("pictures of 3 places"))),
    "events" -> empty.modify(_.events).setTo(Some(JobDetail.Raw("gvp: 10 parts"))),
    "about" -> empty.modify(_.about).setTo(Some(JobDetail.About("the vector map of crete"))),
    "recheck" -> empty
      .modify(_.recheck)
      .setTo(
        Some(
          JobDetail.RecheckJob(
            JobDetail.RecheckJob.All(literal = true),
            JobDetail.RecheckJob.UpTo(7),
            JobDetail.RecheckJob.Since("2026-10-01"),
            JobDetail.RecheckJob.By(""),
            None
          )
        )
      )
  )

  private def job(detail: Option[JobDetail], citekey: Option[JobInfo.Citekey]): JobInfo = JobInfo(
    id = JobInfo.Id("j"),
    kind = JobInfo.Kind.BasemapFetch,
    status = JobInfo.Status.Done,
    citekey = citekey,
    progress = None,
    problems = None,
    sha256 = None,
    createdAt = JobInfo.CreatedAt("1970-01-01T00:00:00Z"),
    updatedAt = JobInfo.UpdatedAt("1970-01-01T00:00:00Z"),
    acquireItem = None,
    detail = detail
  )

  private def subject(record: JobInfo): String =
    JobsOperations
      .markdown(JobsOperations.Show, record.id, record)
      .shown
      .linesIterator
      .find(_.startsWith("subject: "))
      .map(_.stripPrefix("subject: "))
      .getOrElse("-")

  private def original: Vector[String] =
    val input = getClass.getResourceAsStream("/oracle/basemap/master-job-kinds.txt")
    val lines = try String(input.readAllBytes(), UTF_8).linesIterator.toVector
    finally input.close()
    val section = lines.dropWhile(!_.startsWith("basemap-fetch\t"))
    assert(section.nonEmpty)
    section.take(1) ++ section.drop(1).takeWhile(_.startsWith("  "))

  test("the registered basemap kind and every displayed subject match the original record"):
    val composition =
      TestComposition("histmersion { server { port = 8000 } }", Vector.empty, TestComposition.owner).composition
    val entry =
      composition.jobKinds.entries.find(_.kind == Job.Kind("basemap-fetch")).getOrElse(fail("no basemap kind"))
    val stoppable = entry.stoppable == Job.Kinds.Stoppable.Yes
    val header = s"${entry.kind.shown}\t${entry.name.shown}\tstoppable=$stoppable"
    val rows = details.map((name, detail) => s"  $name\t${subject(job(detail = Some(detail), citekey = None))}")
    val cited = s"  citekey\t${subject(job(detail = None, citekey = Some(JobInfo.Citekey("hattusa_1990"))))}"
    assertNoDiff((Vector(header) ++ rows :+ cited).mkString("", "\n", "\n"), original.mkString("", "\n", "\n"))

  test("job subjects preserve initialization, vacuum and recheck variants"):
    val nothing = InitPlan(
      gazetteer = InitPlan.Gazetteer(literal = false),
      periodPresets = InitPlan.Presets(literal = false),
      fetch = Vector.empty,
      check = InitPlan.Check(literal = false)
    )
    val dry = nothing
      .modify(_.fetch)
      .setTo(Vector(InitPlan.Fetch("land"), InitPlan.Fetch("water")))
      .modify(_.check)
      .setTo(InitPlan.Check(literal = true))
    val cases = Vector(
      empty.modify(_.init).setTo(Some(nothing)) -> "nothing to import",
      empty.modify(_.init).setTo(Some(dry)) -> "dry run of land, water",
      empty
        .modify(_.vacuum)
        .setTo(Some(JobDetail.Vacuum(JobDetail.Vacuum.Analyze(literal = false), Vector.empty))) -> "VACUUM of ",
      empty
        .modify(_.recheck)
        .setTo(
          Some(
            JobDetail.RecheckJob(
              JobDetail.RecheckJob.All(literal = false),
              JobDetail.RecheckJob.UpTo(1),
              JobDetail.RecheckJob.Since(""),
              JobDetail.RecheckJob.By(""),
              Some(JobDetail.RecheckJob.Resumes("previous"))
            )
          )
        ) ->
        "the acquisition list's legal re-check of up to 1 due item (resuming job previous)",
      empty
        .modify(_.recheck)
        .setTo(
          Some(
            JobDetail.RecheckJob(
              JobDetail.RecheckJob.All(literal = false),
              JobDetail.RecheckJob.UpTo(7),
              JobDetail.RecheckJob.Since(""),
              JobDetail.RecheckJob.By(""),
              None
            )
          )
        ) ->
        "the acquisition list's legal re-check of up to 7 due items",
      empty
        .modify(_.recheck)
        .setTo(
          Some(
            JobDetail.RecheckJob(
              JobDetail.RecheckJob.All(literal = false),
              JobDetail.RecheckJob.UpTo(0),
              JobDetail.RecheckJob.Since(""),
              JobDetail.RecheckJob.By(""),
              None
            )
          )
        ) ->
        "the acquisition list's legal re-check of up to 0 due items"
    )
    cases.foreach((detail, expected) => assertEquals(subject(job(Some(detail), None)), expected))
    assertEquals(subject(job(None, None)), "-")

  test("job subjects retain priority and malformed vacuum metadata refuses decoding"):
    val fallback = empty.modify(_.about).setTo(Some(JobDetail.About("fallback")))
    val invalid = Vector(
      "not json",
      "[]",
      "{}",
      "{\"analyze\":true,\"tables\":[1]}"
    )
    invalid.foreach { raw =>
      assert(Try(readFromString[JobDetail.Vacuum](raw)).isFailure)
    }
    val detail = fallback
      .modify(_.planHash)
      .setTo(Some(JobDetail.Raw("hash")))
      .modify(_.events)
      .setTo(Some(JobDetail.Raw("events")))
      .modify(_.media)
      .setTo(Some(JobDetail.Raw("media")))
    assertEquals(subject(job(Some(detail), None)), "merge plan hash")
    assertEquals(subject(job(Some(detail), Some(JobInfo.Citekey("cited")))), "cited")
